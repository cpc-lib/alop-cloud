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
import reactor.core.publisher.Sinks;

class GatewayJwtTenantFilterTest {
    private static final Instant NOW = Instant.parse("2026-10-25T12:00:00Z");
    private static final String ISSUER = "https://iam.alop.internal";
    private static final String AUDIENCE = "alop-api";
    private static final GatewayTenantAdmissionAuthority ACTIVE_TENANT = tenantId -> Mono.empty();

    @Test
    void admitsValidJwtAndVerifiedMembershipAndSanitizesForgedIdentityHeaders() {
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        GatewayFilterChain chain = exchange -> {
            downstream.set(exchange);
            return Mono.empty();
        };
        GatewayJwtTenantFilter filter = newFilter(
                token -> Mono.just(validJwt(42L, 100L, 1001L)),
                (jwt, tenantId) -> Mono.just(new TenantContext(tenantId, 1001L, 42L)),
                ACTIVE_TENANT,
                List.of("/api/admin/v1/auth/login"),
                List.of());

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
        AtomicInteger tenantCalls = new AtomicInteger();
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        GatewayFilterChain chain = exchange -> {
            downstream.set(exchange);
            return Mono.empty();
        };
        GatewayJwtTenantFilter filter = newFilter(
                token -> Mono.just(validJwt(42L, 100L, 1001L)),
                (jwt, tenantId) -> {
                    iamCalls.incrementAndGet();
                    return Mono.just(new TenantContext(tenantId, 1001L, 42L));
                },
                tenantId -> {
                    tenantCalls.incrementAndGet();
                    return Mono.empty();
                },
                List.of("/api/admin/v1/auth/login"),
                List.of());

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
        assertEquals(0, tenantCalls.get());

        downstream.set(null);
        MockServerWebExchange bypassAttempt = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/admin/v1/auth/login/extra").build());
        filter.filter(bypassAttempt, chain).block();
        assertNull(downstream.get());
        assertEquals(HttpStatus.UNAUTHORIZED, bypassAttempt.getResponse().getStatusCode());
    }

    @Test
    void invalidJwtReturns401WithoutCallingIamOrTenant() {
        AtomicInteger iamCalls = new AtomicInteger();
        AtomicInteger tenantCalls = new AtomicInteger();
        ReactiveJwtDecoder failingDecoder = token -> Mono.error(new BadJwtException("invalid signature"));
        GatewayJwtTenantFilter filter = newFilter(
                failingDecoder,
                (jwt, tenantId) -> {
                    iamCalls.incrementAndGet();
                    return Mono.just(new TenantContext(tenantId, 1001L, 42L));
                },
                tenantId -> {
                    tenantCalls.incrementAndGet();
                    return Mono.empty();
                },
                List.of(),
                List.of());

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tampered")
                        .header("X-Tenant-Id", "100")
                        .build());

        filter.filter(exchange, ex -> { throw new AssertionError("Must not reach downstream"); }).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertEquals(0, iamCalls.get());
        assertEquals(0, tenantCalls.get());
    }

    @Test
    void missingHeadersInvalidClaimsAndTenantMismatchFailClosedWithoutCallingIamOrTenant() {
        AtomicInteger decoderCalls = new AtomicInteger();
        AtomicInteger iamCalls = new AtomicInteger();
        AtomicInteger tenantCalls = new AtomicInteger();
        GatewayJwtTenantFilter filter = newFilter(
                token -> {
                    decoderCalls.incrementAndGet();
                    return Mono.just(validJwt(42L, 100L, 1001L));
                },
                (jwt, tenantId) -> {
                    iamCalls.incrementAndGet();
                    return Mono.just(new TenantContext(tenantId, 1001L, 42L));
                },
                tenantId -> {
                    tenantCalls.incrementAndGet();
                    return Mono.empty();
                },
                List.of("/api/admin/v1/auth/login"),
                List.of());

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
        assertEquals(0, tenantCalls.get());

        MockServerWebExchange mismatch = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Tenant-Id", "200")
                        .build());
        filter.filter(mismatch, ex -> { throw new AssertionError("Must not reach downstream"); }).block();
        assertEquals(HttpStatus.FORBIDDEN, mismatch.getResponse().getStatusCode());
        assertEquals(1, decoderCalls.get());
        assertEquals(0, iamCalls.get());
        assertEquals(0, tenantCalls.get());

        Jwt hs256Jwt = new Jwt("valid-token", NOW.minusSeconds(10), NOW.plusSeconds(300),
                Map.of("alg", "HS256", "typ", "JWT"),
                Map.of("sub", "42", "iss", ISSUER, "aud", List.of(AUDIENCE),
                        "tenantId", 100L, "membershipId", 1001L, "exp", NOW.plusSeconds(300)));
        GatewayJwtTenantFilter algFilter = newFilter(
                token -> Mono.just(hs256Jwt),
                (jwt, tenantId) -> {
                    iamCalls.incrementAndGet();
                    return Mono.just(new TenantContext(tenantId, 1001L, 42L));
                },
                tenantId -> {
                    tenantCalls.incrementAndGet();
                    return Mono.empty();
                },
                List.of(),
                List.of());
        MockServerWebExchange hs256Ex = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Tenant-Id", "100")
                        .build());
        algFilter.filter(hs256Ex, ex -> { throw new AssertionError("Must not reach downstream"); }).block();
        assertEquals(HttpStatus.UNAUTHORIZED, hs256Ex.getResponse().getStatusCode());
        assertEquals(0, iamCalls.get());
        assertEquals(0, tenantCalls.get());
    }

    @Test
    void downstreamExceptionPropagatesUntouchedRatherThanBecoming503() {
        GatewayJwtTenantFilter filter = newFilter(
                token -> Mono.just(validJwt(42L, 100L, 1001L)),
                (jwt, tenantId) -> Mono.just(new TenantContext(tenantId, 1001L, 42L)),
                ACTIVE_TENANT,
                List.of(),
                List.of());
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
    void mapsIamAndTenantFailuresAndEnforcesDeterministicIamFirstPrecedenceAgainstTenantOracle() {
        assertFilterOutcome(new GatewayMembershipAuthenticationException(), null,
                HttpStatus.UNAUTHORIZED, "TENANT_CONTEXT_REQUIRED");
        assertFilterOutcome(new BusinessException(CommonErrors.TENANT_ACCESS_DENIED), null,
                HttpStatus.FORBIDDEN, "TENANT_ACCESS_DENIED");
        assertFilterOutcome(new GatewayIamUnavailableException(), null,
                HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE");

        // IAM active + Tenant disabled / unavailable.
        assertFilterOutcome(null, new BusinessException(CommonErrors.TENANT_DISABLED),
                HttpStatus.FORBIDDEN, "TENANT_DISABLED");
        assertFilterOutcome(null, new GatewayTenantUnavailableException(),
                HttpStatus.SERVICE_UNAVAILABLE, "TENANT_UNAVAILABLE");

        // Anti-oracle precedence: IAM 401/403/503 ALWAYS wins over Tenant 403 TENANT_DISABLED.
        assertFilterOutcome(new GatewayMembershipAuthenticationException(),
                new BusinessException(CommonErrors.TENANT_DISABLED),
                HttpStatus.UNAUTHORIZED, "TENANT_CONTEXT_REQUIRED");
        assertFilterOutcome(new BusinessException(CommonErrors.TENANT_ACCESS_DENIED),
                new BusinessException(CommonErrors.TENANT_DISABLED),
                HttpStatus.FORBIDDEN, "TENANT_ACCESS_DENIED");
        assertFilterOutcome(new GatewayIamUnavailableException(),
                new BusinessException(CommonErrors.TENANT_DISABLED),
                HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE");
    }

    @Test
    void invokesIamAndTenantAdmissionInParallelAndSupportsExactCallbackBypassPaths() {
        // 1. Parallelism proof: Tenant admission is invoked BEFORE IAM mono completes.
        Sinks.One<TenantContext> iamGate = Sinks.one();
        AtomicInteger tenantCalls = new AtomicInteger();
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        GatewayJwtTenantFilter parallelFilter = newFilter(
                token -> Mono.just(validJwt(42L, 100L, 1001L)),
                (jwt, tenantId) -> iamGate.asMono(),
                tenantId -> {
                    tenantCalls.incrementAndGet();
                    return Mono.empty();
                },
                List.of(),
                List.of("/api/callback/v1/payments/alipay"));

        MockServerWebExchange parallelEx = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Tenant-Id", "100")
                        .build());
        var sub = parallelFilter.filter(parallelEx, ex -> {
            downstream.set(ex);
            return Mono.empty();
        }).subscribe();
        assertEquals(1, tenantCalls.get(), "Tenant admission must run in parallel before IAM finishes");
        assertNull(downstream.get());
        iamGate.tryEmitValue(new TenantContext(100L, 1001L, 42L));
        assertNotNull(downstream.get());
        sub.dispose();

        // 2. Exact bypass path skips Tenant admission while STILL requiring IAM membership and header scrubbing.
        AtomicInteger iamCalls = new AtomicInteger();
        AtomicInteger bypassedTenantCalls = new AtomicInteger();
        GatewayJwtTenantFilter bypassFilter = newFilter(
                token -> Mono.just(validJwt(42L, 100L, 1001L)),
                (jwt, tenantId) -> {
                    iamCalls.incrementAndGet();
                    return Mono.just(new TenantContext(tenantId, 1001L, 42L));
                },
                tenantId -> {
                    bypassedTenantCalls.incrementAndGet();
                    return Mono.error(new BusinessException(CommonErrors.TENANT_DISABLED));
                },
                List.of(),
                List.of("/api/callback/v1/payments/alipay"));

        downstream.set(null);
        MockServerWebExchange callbackEx = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/callback/v1/payments/alipay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Tenant-Id", "100")
                        .header("X-Alop-Spoof", "bad")
                        .build());
        bypassFilter.filter(callbackEx, ex -> {
            downstream.set(ex);
            return Mono.empty();
        }).block();
        assertNotNull(downstream.get());
        assertNull(downstream.get().getRequest().getHeaders().getFirst("X-Alop-Spoof"));
        assertEquals(1, iamCalls.get());
        assertEquals(0, bypassedTenantCalls.get());

        // Non-exact/encoded bypass path attempt is NOT bypassed and gets blocked by Tenant disabled.
        for (String path : List.of(
                "/api/callback/v1/payments/alipay/extra",
                "/api/callback/v1/payments/%61lipay",
                "/api/callback/v1/payments/alipay/")) {
            downstream.set(null);
            MockServerWebExchange ex = MockServerWebExchange.from(
                    MockServerHttpRequest.post(path)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("X-Tenant-Id", "100")
                            .build());
            bypassFilter.filter(ex, c -> {
                downstream.set(c);
                return Mono.empty();
            }).block();
            assertNull(downstream.get(), "Path must not bypass tenant check: " + path);
            assertEquals(HttpStatus.FORBIDDEN, ex.getResponse().getStatusCode());
        }
    }

    @Test
    void sanitizesMixedCaseHeadersScrubsPreexistingAttributeAndBlocksBypassVectors() {
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        GatewayFilterChain chain = exchange -> {
            downstream.set(exchange);
            return Mono.empty();
        };
        GatewayJwtTenantFilter filter = newFilter(
                token -> Mono.just(validJwt(42L, 100L, 1001L)),
                (jwt, tenantId) -> Mono.just(new TenantContext(tenantId, 1001L, 42L)),
                ACTIVE_TENANT,
                List.of("/api/admin/v1/auth/login"),
                List.of());

        MockServerWebExchange publicEx = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/admin/v1/auth/login")
                        .header("x-user-id", "77")
                        .header("X-MEMBERSHIP-ID", "88")
                        .header("x-alop-trace", "forged")
                        .build());
        publicEx.getAttributes().put(GatewayJwtTenantFilter.TENANT_CONTEXT_ATTRIBUTE,
                new TenantContext(999L, 999L, 999L));
        filter.filter(publicEx, chain).block();
        assertNotNull(downstream.get());
        assertNull(downstream.get().getRequest().getHeaders().getFirst("x-user-id"));
        assertNull(downstream.get().getRequest().getHeaders().getFirst("X-MEMBERSHIP-ID"));
        assertNull(downstream.get().getRequest().getHeaders().getFirst("x-alop-trace"));
        assertNull(downstream.get().getAttribute(GatewayJwtTenantFilter.TENANT_CONTEXT_ATTRIBUTE));

        for (String bypassPath : List.of(
                "/api/admin/v1/auth/%6cogin",
                "/api/admin/v1/auth/login/",
                "/api/admin/v1/users/../auth/login",
                "//api/admin/v1/auth/login")) {
            downstream.set(null);
            MockServerWebExchange ex = MockServerWebExchange.from(
                    MockServerHttpRequest.post(bypassPath).build());
            ex.getAttributes().put(GatewayJwtTenantFilter.TENANT_CONTEXT_ATTRIBUTE,
                    new TenantContext(100L, 1001L, 42L));
            filter.filter(ex, chain).block();
            assertNull(downstream.get(), "Path must not bypass auth: " + bypassPath);
            assertEquals(HttpStatus.UNAUTHORIZED, ex.getResponse().getStatusCode());
            assertNull(ex.getAttribute(GatewayJwtTenantFilter.TENANT_CONTEXT_ATTRIBUTE));
        }
    }

    @Test
    void rejectsDuplicateHeadersBadTimeWindowsMalformedClaimsAndMismatchedOrEmptyAuthorityResult() {
        AtomicInteger decoderCalls = new AtomicInteger();
        AtomicInteger iamCalls = new AtomicInteger();
        GatewayJwtTenantFilter filter = newFilter(
                token -> {
                    decoderCalls.incrementAndGet();
                    return Mono.just(validJwt(42L, 100L, 1001L));
                },
                (jwt, tenantId) -> {
                    iamCalls.incrementAndGet();
                    return Mono.just(new TenantContext(tenantId, 1001L, 42L));
                },
                ACTIVE_TENANT,
                List.of(),
                List.of());

        MockServerWebExchange dupAuth = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer a", "Bearer b")
                        .header("X-Tenant-Id", "100")
                        .build());
        filter.filter(dupAuth, ex -> { throw new AssertionError(); }).block();
        assertEquals(HttpStatus.UNAUTHORIZED, dupAuth.getResponse().getStatusCode());

        MockServerWebExchange dupTenant = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer a")
                        .header("X-Tenant-Id", "100", "200")
                        .build());
        filter.filter(dupTenant, ex -> { throw new AssertionError(); }).block();
        assertEquals(HttpStatus.UNAUTHORIZED, dupTenant.getResponse().getStatusCode());
        assertEquals(0, decoderCalls.get());
        assertEquals(0, iamCalls.get());

        List<Map<String, Object>> badClaims = List.of(
                Map.of("sub", "42", "iss", ISSUER, "aud", List.of(AUDIENCE), "tenantId", 100L, "membershipId", 1001L, "exp", NOW.minusSeconds(1)),
                Map.of("sub", "42", "iss", ISSUER, "aud", List.of(AUDIENCE), "tenantId", 100L, "membershipId", 1001L, "nbf", NOW.plusSeconds(10), "exp", NOW.plusSeconds(300)),
                Map.of("sub", "42", "iss", ISSUER, "aud", List.of(AUDIENCE), "tenantId", 100L, "membershipId", 1001L, "iat", NOW.plusSeconds(10), "exp", NOW.plusSeconds(300)),
                Map.of("sub", "42", "iss", ISSUER, "aud", List.of(AUDIENCE), "tenantId", 100L, "membershipId", 1001L, "exp", "not-an-instant"),
                Map.of("sub", 42L, "iss", ISSUER, "aud", List.of(AUDIENCE), "tenantId", 100L, "membershipId", 1001L, "exp", NOW.plusSeconds(300)));
        for (Map<String, Object> claims : badClaims) {
            Jwt badJwt = new Jwt("valid-token", NOW.minusSeconds(10), NOW.plusSeconds(300),
                    Map.of("alg", "RS256", "typ", "JWT"), claims);
            GatewayJwtTenantFilter claimFilter = newFilter(
                    token -> Mono.just(badJwt),
                    (jwt, tenantId) -> {
                        iamCalls.incrementAndGet();
                        return Mono.just(new TenantContext(tenantId, 1001L, 42L));
                    },
                    ACTIVE_TENANT,
                    List.of(),
                    List.of());
            MockServerWebExchange ex = MockServerWebExchange.from(
                    MockServerHttpRequest.get("/api/admin/v1/assets")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("X-Tenant-Id", "100")
                            .build());
            claimFilter.filter(ex, c -> { throw new AssertionError(); }).block();
            assertEquals(HttpStatus.UNAUTHORIZED, ex.getResponse().getStatusCode());
            assertEquals(0, iamCalls.get());
        }

        for (GatewayMembershipAuthority brokenAuthority : List.<GatewayMembershipAuthority>of(
                (jwt, tenantId) -> Mono.just(new TenantContext(tenantId, 9999L, 42L)),
                (jwt, tenantId) -> Mono.empty())) {
            GatewayJwtTenantFilter brokenFilter = newFilter(
                    token -> Mono.just(validJwt(42L, 100L, 1001L)),
                    brokenAuthority,
                    ACTIVE_TENANT,
                    List.of(),
                    List.of());
            MockServerWebExchange ex = MockServerWebExchange.from(
                    MockServerHttpRequest.get("/api/admin/v1/assets")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("X-Tenant-Id", "100")
                            .build());
            brokenFilter.filter(ex, c -> { throw new AssertionError(); }).block();
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getResponse().getStatusCode());
        }
    }

    private static void assertFilterOutcome(RuntimeException iamError, RuntimeException tenantError,
            HttpStatus expectedStatus, String expectedCode) {
        AtomicInteger iamCalls = new AtomicInteger();
        AtomicInteger tenantCalls = new AtomicInteger();
        GatewayJwtTenantFilter filter = newFilter(
                token -> Mono.just(validJwt(42L, 100L, 1001L)),
                (jwt, tenantId) -> {
                    iamCalls.incrementAndGet();
                    return iamError != null
                            ? Mono.error(iamError)
                            : Mono.just(new TenantContext(tenantId, 1001L, 42L));
                },
                tenantId -> {
                    tenantCalls.incrementAndGet();
                    return tenantError != null ? Mono.error(tenantError) : Mono.empty();
                },
                List.of(),
                List.of());

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Tenant-Id", "100")
                        .build());

        filter.filter(exchange, ex -> { throw new AssertionError("Must not reach downstream"); }).block();

        assertEquals(expectedStatus, exchange.getResponse().getStatusCode());
        assertEquals("{\"code\":\"" + expectedCode + "\"}", exchange.getResponse().getBodyAsString().block());
        assertEquals(1, iamCalls.get());
        assertEquals(1, tenantCalls.get());
    }

    private static GatewayJwtTenantFilter newFilter(ReactiveJwtDecoder decoder,
            GatewayMembershipAuthority iamAuthority,
            GatewayTenantAdmissionAuthority tenantAuthority,
            List<String> publicPaths,
            List<String> tenantBypassPaths) {
        return new GatewayJwtTenantFilter(
                decoder, iamAuthority, tenantAuthority, ISSUER, AUDIENCE,
                Clock.fixed(NOW, ZoneOffset.UTC),
                new GatewayAuthRoutePolicy(publicPaths),
                new GatewayAuthRoutePolicy(tenantBypassPaths));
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
