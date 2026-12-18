package com.company.alop.gateway.security;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

class IamMembershipAuthorityClientTest {
    @Test
    void verifiesActiveMembershipAndSendsExactPathAndHeadersWithNoRetry() {
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<ClientRequest> captured = new AtomicReference<>();
        WebClient webClient = WebClient.builder()
                .baseUrl("https://iam.internal:8443")
                .exchangeFunction(req -> {
                    calls.incrementAndGet();
                    captured.set(req);
                    return Mono.just(jsonResponse(HttpStatus.OK,
                            "{\"userId\":42,\"tenantId\":100,\"membershipId\":1001}"));
                })
                .build();
        IamMembershipAuthorityClient client = new IamMembershipAuthorityClient(
                webClient, Duration.ofMillis(500), 128);

        TenantContext ctx = client.verify(jwt(42L, 100L, 1001L), 100L).block();

        assertNotNull(ctx);
        assertEquals(100L, ctx.tenantId());
        assertEquals(1001L, ctx.membershipId());
        assertEquals(42L, ctx.userId());
        assertEquals(1, calls.get());
        assertEquals(HttpMethod.POST, captured.get().method());
        assertEquals("/internal/iam/v1/membership/verify", captured.get().url().getPath());
        assertEquals("Bearer signed-jwt", captured.get().headers().getFirst(HttpHeaders.AUTHORIZATION));
        assertEquals("100", captured.get().headers().getFirst("X-Selected-Tenant-Id"));
    }

    @Test
    void maps401And403And5xxAndTimeoutAndMalformed200WithoutRetrying() {
        AtomicInteger calls = new AtomicInteger();
        IamMembershipAuthorityClient unauthorizedClient = new IamMembershipAuthorityClient(
                WebClient.builder().baseUrl("https://iam.internal:8443").exchangeFunction(req -> {
                    calls.incrementAndGet();
                    return Mono.just(jsonResponse(HttpStatus.UNAUTHORIZED, "{\"code\":\"TENANT_CONTEXT_REQUIRED\"}"));
                }).build(), Duration.ofMillis(500), 128);
        assertThrows(GatewayMembershipAuthenticationException.class,
                () -> unauthorizedClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertEquals(1, calls.get());

        calls.set(0);
        IamMembershipAuthorityClient forbiddenClient = new IamMembershipAuthorityClient(
                WebClient.builder().baseUrl("https://iam.internal:8443").exchangeFunction(req -> {
                    calls.incrementAndGet();
                    return Mono.just(jsonResponse(HttpStatus.FORBIDDEN, "{\"code\":\"TENANT_ACCESS_DENIED\"}"));
                }).build(), Duration.ofMillis(500), 128);
        BusinessException denied = assertThrows(BusinessException.class,
                () -> forbiddenClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertEquals(CommonErrors.TENANT_ACCESS_DENIED, denied.error());
        assertEquals(1, calls.get());

        calls.set(0);
        IamMembershipAuthorityClient serverErrClient = new IamMembershipAuthorityClient(
                WebClient.builder().baseUrl("https://iam.internal:8443").exchangeFunction(req -> {
                    calls.incrementAndGet();
                    return Mono.just(jsonResponse(HttpStatus.SERVICE_UNAVAILABLE, "{\"code\":\"IAM_UNAVAILABLE\"}"));
                }).build(), Duration.ofMillis(500), 128);
        assertThrows(GatewayIamUnavailableException.class,
                () -> serverErrClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertEquals(1, calls.get());

        calls.set(0);
        IamMembershipAuthorityClient slowClient = new IamMembershipAuthorityClient(
                WebClient.builder().baseUrl("https://iam.internal:8443").exchangeFunction(req -> {
                    calls.incrementAndGet();
                    return Mono.delay(Duration.ofMillis(300))
                            .map(ignored -> jsonResponse(HttpStatus.OK,
                                    "{\"userId\":42,\"tenantId\":100,\"membershipId\":1001}"));
                }).build(), Duration.ofMillis(50), 128);
        assertThrows(GatewayIamUnavailableException.class,
                () -> slowClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertEquals(1, calls.get());

        // Mismatched response identity from IAM fails closed as unavailable.
        IamMembershipAuthorityClient mismatchedClient = new IamMembershipAuthorityClient(
                WebClient.builder().baseUrl("https://iam.internal:8443").exchangeFunction(req ->
                        Mono.just(jsonResponse(HttpStatus.OK,
                                "{\"userId\":999,\"tenantId\":100,\"membershipId\":1001}"))).build(),
                Duration.ofMillis(500), 128);
        assertThrows(GatewayIamUnavailableException.class,
                () -> mismatchedClient.verify(jwt(42L, 100L, 1001L), 100L).block());
    }

    @Test
    void enforcesMaxInFlightCapAndReleasesPermitAfterCompletion() {
        Sinks.One<ClientResponse> gate = Sinks.one();
        AtomicInteger calls = new AtomicInteger();
        IamMembershipAuthorityClient client = new IamMembershipAuthorityClient(
                WebClient.builder().baseUrl("https://iam.internal:8443").exchangeFunction(req -> {
                    int n = calls.incrementAndGet();
                    return n == 1 ? gate.asMono()
                            : Mono.just(jsonResponse(HttpStatus.OK,
                                    "{\"userId\":42,\"tenantId\":100,\"membershipId\":1001}"));
                }).build(), Duration.ofSeconds(5), 1);

        AtomicReference<TenantContext> firstResult = new AtomicReference<>();
        var disposable = client.verify(jwt(42L, 100L, 1001L), 100L).subscribe(firstResult::set);

        // Second concurrent call immediately rejected with 503 without calling IAM.
        assertThrows(GatewayIamUnavailableException.class,
                () -> client.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertEquals(1, calls.get());

        // Complete first call -> permit released -> subsequent call succeeds.
        gate.tryEmitValue(jsonResponse(HttpStatus.OK,
                "{\"userId\":42,\"tenantId\":100,\"membershipId\":1001}"));
        assertNotNull(firstResult.get());
        disposable.dispose();

        TenantContext afterRelease = client.verify(jwt(42L, 100L, 1001L), 100L).block();
        assertNotNull(afterRelease);
        assertEquals(1001L, afterRelease.membershipId());
        assertEquals(2, calls.get());
    }

    @Test
    void releasesPermitWithoutUnderflowOnCancelTimeoutErrorsNon200AndSyncThrow() {
        // 1. Subscriber cancellation while in-flight releases permit.
        Sinks.One<ClientResponse> cancelledGate = Sinks.one();
        AtomicInteger cancelCalls = new AtomicInteger();
        IamMembershipAuthorityClient cancelClient = new IamMembershipAuthorityClient(
                WebClient.builder().baseUrl("https://iam.internal:8443").exchangeFunction(req -> {
                    int n = cancelCalls.incrementAndGet();
                    return n == 1 ? cancelledGate.asMono()
                            : Mono.just(jsonResponse(HttpStatus.OK,
                                    "{\"userId\":42,\"tenantId\":100,\"membershipId\":1001}"));
                }).build(), Duration.ofSeconds(5), 1);
        var inFlight = cancelClient.verify(jwt(42L, 100L, 1001L), 100L).subscribe();
        assertThrows(GatewayIamUnavailableException.class,
                () -> cancelClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        inFlight.dispose();
        assertNotNull(cancelClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertEquals(2, cancelCalls.get());

        // 2. Timeout, 401, 403, 204, 302, 404, 503, and synchronous throw each release permit cleanly.
        AtomicInteger step = new AtomicInteger();
        IamMembershipAuthorityClient errorClient = new IamMembershipAuthorityClient(
                WebClient.builder().baseUrl("https://iam.internal:8443").exchangeFunction(req -> switch (step.incrementAndGet()) {
                    case 1 -> Mono.delay(Duration.ofMillis(200))
                            .map(ignored -> jsonResponse(HttpStatus.OK, "{\"userId\":42,\"tenantId\":100,\"membershipId\":1001}"));
                    case 2 -> Mono.just(jsonResponse(HttpStatus.UNAUTHORIZED, "{\"code\":\"TENANT_CONTEXT_REQUIRED\"}"));
                    case 3 -> Mono.just(jsonResponse(HttpStatus.FORBIDDEN, "{\"code\":\"TENANT_ACCESS_DENIED\"}"));
                    case 4 -> Mono.just(ClientResponse.create(HttpStatus.NO_CONTENT).build());
                    case 5 -> Mono.just(ClientResponse.create(HttpStatus.FOUND).header("Location", "https://evil").build());
                    case 6 -> Mono.just(ClientResponse.create(HttpStatus.NOT_FOUND).build());
                    case 7 -> Mono.just(jsonResponse(HttpStatus.SERVICE_UNAVAILABLE, "{\"code\":\"IAM_UNAVAILABLE\"}"));
                    case 8 -> throw new IllegalStateException("sync exchange error");
                    default -> Mono.just(jsonResponse(HttpStatus.OK, "{\"userId\":42,\"tenantId\":100,\"membershipId\":1001}"));
                }).build(), Duration.ofMillis(40), 1);

        assertThrows(GatewayIamUnavailableException.class, () -> errorClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertThrows(GatewayMembershipAuthenticationException.class, () -> errorClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertThrows(BusinessException.class, () -> errorClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertThrows(GatewayIamUnavailableException.class, () -> errorClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertThrows(GatewayIamUnavailableException.class, () -> errorClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertThrows(GatewayIamUnavailableException.class, () -> errorClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertThrows(GatewayIamUnavailableException.class, () -> errorClient.verify(jwt(42L, 100L, 1001L), 100L).block());
        assertThrows(GatewayIamUnavailableException.class, () -> errorClient.verify(jwt(42L, 100L, 1001L), 100L).block());

        // Permit still exactly 1 (no leak, no negative underflow): call 9 succeeds.
        TenantContext recovered = errorClient.verify(jwt(42L, 100L, 1001L), 100L).block();
        assertNotNull(recovered);
        assertEquals(1001L, recovered.membershipId());
        assertEquals(9, step.get());
    }

    private static Jwt jwt(long userId, long tenantId, long membershipId) {
        Instant now = Instant.now();
        return new Jwt("signed-jwt", now.minusSeconds(10), now.plusSeconds(300),
                Map.of("alg", "RS256", "typ", "JWT"),
                Map.of("sub", Long.toString(userId),
                        "iss", "https://iam.alop.internal",
                        "aud", List.of("alop-api"),
                        "tenantId", tenantId,
                        "membershipId", membershipId,
                        "exp", now.plusSeconds(300)));
    }

    private static ClientResponse jsonResponse(HttpStatus status, String json) {
        return ClientResponse.create(status)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body(json)
                .build();
    }
}
