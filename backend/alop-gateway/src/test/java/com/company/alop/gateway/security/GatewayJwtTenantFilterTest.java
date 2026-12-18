package com.company.alop.gateway.security;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

class GatewayJwtTenantFilterTest {
    private static final Instant NOW = Instant.parse("2026-10-25T12:00:00Z");
    private static final String ISSUER = "https://iam.alop.internal";
    private static final String AUDIENCE = "alop-api";

    @Test
    void admitsValidJwtAndVerifiedMembershipAndSanitizesForgedIdentityHeaders() {
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        GatewayFilterChain chain = exchange -> {
            downstream.set(exchange);
            return Mono.empty();
        };
        GatewayJwtTenantFilter filter = new GatewayJwtTenantFilter(
                token -> Mono.just(validJwt(42L, 100L, 1001L)),
                (jwt, tenantId) -> Mono.just(new TenantContext(tenantId, 1001L, 42L)),
                ISSUER, AUDIENCE, Clock.fixed(NOW, ZoneOffset.UTC),
                new GatewayAuthRoutePolicy(List.of("/api/admin/v1/auth/login")));

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Tenant-Id", "100")
                        .header("X-User-Id", "999")
                        .header("X-Membership-Id", "888")
                        .header("X-Alop-Internal", "spoofed")
                        .header("X-Request-Id", "req-1")
                        .build());

        filter.filter(exchange, chain).block();

        assertNotNull(downstream.get());
        HttpHeaders forwardedHeaders = downstream.get().getRequest().getHeaders();
        assertNull(forwardedHeaders.getFirst("X-User-Id"));
        assertNull(forwardedHeaders.getFirst("X-Membership-Id"));
        assertNull(forwardedHeaders.getFirst("X-Alop-Internal"));
        assertEquals("req-1", forwardedHeaders.getFirst("X-Request-Id"));
        TenantContext ctx = downstream.get().getAttribute(GatewayJwtTenantFilter.TENANT_CONTEXT_ATTRIBUTE);
        assertNotNull(ctx);
        assertEquals(100L, ctx.tenantId());
        assertEquals(1001L, ctx.membershipId());
        assertEquals(42L, ctx.userId());
    }

    @Test
    void publicPathSanitizesForgedHeadersAndUnconfiguredPathsRemainProtected() {
        AtomicInteger iamCalls = new AtomicInteger();
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        GatewayFilterChain chain = exchange -> {
            downstream.set(exchange);
            return Mono.empty();
        };
        GatewayJwtTenantFilter filter = new GatewayJwtTenantFilter(
                token -> Mono.just(validJwt(42L, 100L, 1001L)),
                (jwt, tenantId) -> {
                    iamCalls.incrementAndGet();
                    return Mono.just(new TenantContext(tenantId, 1001L, 42L));
                },
                ISSUER, AUDIENCE, Clock.fixed(NOW, ZoneOffset.UTC),
                new GatewayAuthRoutePolicy(List.of("/api/admin/v1/auth/login")));

        // Exact configured public path passes after header sanitization without calling IAM.
        MockServerWebExchange publicEx = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/admin/v1/auth/login")
                        .header("X-User-Id", "1")
                        .header("X-Alop-Role", "SUPER")
                        .build());
        filter.filter(publicEx, chain).block();
        assertNotNull(downstream.get());
        assertNull(downstream.get().getRequest().getHeaders().getFirst("X-User-Id"));
        assertNull(downstream.get().getRequest().getHeaders().getFirst("X-Alop-Role"));
        assertEquals(0, iamCalls.get());

        // Prefix-like unconfigured path is NOT bypassed.
        downstream.set(null);
        MockServerWebExchange bypassAttempt = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/admin/v1/auth/login/extra").build());
        filter.filter(bypassAttempt, chain).block();
        assertNull(downstream.get());
        assertEquals(HttpStatus.UNAUTHORIZED, bypassAttempt.getResponse().getStatusCode());
    }

    @Test
    void invalidJwtReturns401WithoutCallingIam() {
        AtomicInteger iamCalls = new AtomicInteger();
        ReactiveJwtDecoder failingDecoder = token -> Mono.error(new BadJwtException("invalid signature"));
        GatewayJwtTenantFilter filter = new GatewayJwtTenantFilter(
                failingDecoder,
                (jwt, tenantId) -> {
                    iamCalls.incrementAndGet();
                    return Mono.just(new TenantContext(tenantId, 1001L, 42L));
                },
                ISSUER, AUDIENCE, Clock.fixed(NOW, ZoneOffset.UTC),
                new GatewayAuthRoutePolicy(List.of()));

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tampered")
                        .header("X-Tenant-Id", "100")
                        .build());

        filter.filter(exchange, ex -> { throw new AssertionError("Must not reach downstream"); }).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertEquals(0, iamCalls.get());
    }

    @Test
    void missingHeadersInvalidClaimsAndTenantMismatchFailClosedWithoutCallingIam() {
        AtomicInteger decoderCalls = new AtomicInteger();
        AtomicInteger iamCalls = new AtomicInteger();
        GatewayJwtTenantFilter filter = new GatewayJwtTenantFilter(
                token -> {
                    decoderCalls.incrementAndGet();
                    return Mono.just(validJwt(42L, 100L, 1001L));
                },
                (jwt, tenantId) -> {
                    iamCalls.incrementAndGet();
                    return Mono.just(new TenantContext(tenantId, 1001L, 42L));
                },
                ISSUER, AUDIENCE, Clock.fixed(NOW, ZoneOffset.UTC),
                new GatewayAuthRoutePolicy(List.of("/api/admin/v1/auth/login")));

        // Missing X-Tenant-Id -> 401 before decoder or IAM.
        MockServerWebExchange missingTenant = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer secret-token-xyz")
                        .build());
        filter.filter(missingTenant, ex -> { throw new AssertionError("Must not reach downstream"); }).block();
        assertEquals(HttpStatus.UNAUTHORIZED, missingTenant.getResponse().getStatusCode());
        String body = missingTenant.getResponse().getBodyAsString().block();
        assertNotNull(body);
        assertFalse(body.contains("secret-token-xyz"));
        assertEquals(0, decoderCalls.get());
        assertEquals(0, iamCalls.get());

        // Token tenant 100 vs selected tenant 200 -> 403 without calling IAM.
        MockServerWebExchange mismatch = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Tenant-Id", "200")
                        .build());
        filter.filter(mismatch, ex -> { throw new AssertionError("Must not reach downstream"); }).block();
        assertEquals(HttpStatus.FORBIDDEN, mismatch.getResponse().getStatusCode());
        assertEquals(1, decoderCalls.get());
        assertEquals(0, iamCalls.get());

        // Non-RS256 alg rejected locally without calling IAM.
        Jwt hs256Jwt = new Jwt("valid-token", NOW.minusSeconds(10), NOW.plusSeconds(300),
                Map.of("alg", "HS256", "typ", "JWT"),
                Map.of("sub", "42", "iss", ISSUER, "aud", List.of(AUDIENCE),
                        "tenantId", 100L, "membershipId", 1001L, "exp", NOW.plusSeconds(300)));
        GatewayJwtTenantFilter algFilter = new GatewayJwtTenantFilter(
                token -> Mono.just(hs256Jwt),
                (jwt, tenantId) -> {
                    iamCalls.incrementAndGet();
                    return Mono.just(new TenantContext(tenantId, 1001L, 42L));
                },
                ISSUER, AUDIENCE, Clock.fixed(NOW, ZoneOffset.UTC),
                new GatewayAuthRoutePolicy(List.of()));
        MockServerWebExchange hs256Ex = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Tenant-Id", "100")
                        .build());
        algFilter.filter(hs256Ex, ex -> { throw new AssertionError("Must not reach downstream"); }).block();
        assertEquals(HttpStatus.UNAUTHORIZED, hs256Ex.getResponse().getStatusCode());
        assertEquals(0, iamCalls.get());
    }

    @Test
    void downstreamExceptionPropagatesUntouchedRatherThanBecoming503() {
        GatewayJwtTenantFilter filter = new GatewayJwtTenantFilter(
                token -> Mono.just(validJwt(42L, 100L, 1001L)),
                (jwt, tenantId) -> Mono.just(new TenantContext(tenantId, 1001L, 42L)),
                ISSUER, AUDIENCE, Clock.fixed(NOW, ZoneOffset.UTC),
                new GatewayAuthRoutePolicy(List.of()));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Tenant-Id", "100")
                        .build());
        IllegalStateException downstreamBoom = new IllegalStateException("downstream-boom");
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> filter.filter(exchange, ex -> Mono.error(downstreamBoom)).block());
        assertSame(downstreamBoom, thrown);
    }

    @Test
    void mapsIam401To401Iam403To403AndIamUnavailableTo503WithoutRetrying() {
        assertFilterStatus(new GatewayMembershipAuthenticationException(), HttpStatus.UNAUTHORIZED);
        assertFilterStatus(new BusinessException(CommonErrors.TENANT_ACCESS_DENIED), HttpStatus.FORBIDDEN);
        assertFilterStatus(new GatewayIamUnavailableException(), HttpStatus.SERVICE_UNAVAILABLE);
    }

    private static void assertFilterStatus(RuntimeException iamError, HttpStatus expectedStatus) {
        AtomicInteger calls = new AtomicInteger();
        GatewayJwtTenantFilter filter = new GatewayJwtTenantFilter(
                token -> Mono.just(validJwt(42L, 100L, 1001L)),
                (jwt, tenantId) -> {
                    calls.incrementAndGet();
                    return Mono.error(iamError);
                },
                ISSUER, AUDIENCE, Clock.fixed(NOW, ZoneOffset.UTC),
                new GatewayAuthRoutePolicy(List.of()));

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Tenant-Id", "100")
                        .build());

        filter.filter(exchange, ex -> { throw new AssertionError("Must not reach downstream"); }).block();

        assertEquals(expectedStatus, exchange.getResponse().getStatusCode());
        assertEquals(1, calls.get());
    }

    private static Jwt validJwt(long userId, long tenantId, long membershipId) {
        return new Jwt("valid-token", NOW.minusSeconds(10), NOW.plusSeconds(300),
                Map.of("alg", "RS256", "typ", "JWT"),
                Map.of("sub", Long.toString(userId),
                        "iss", ISSUER,
                        "aud", List.of(AUDIENCE),
                        "tenantId", tenantId,
                        "membershipId", membershipId,
                        "iat", NOW.minusSeconds(10),
                        "nbf", NOW.minusSeconds(10),
                        "exp", NOW.plusSeconds(300)));
    }
}
