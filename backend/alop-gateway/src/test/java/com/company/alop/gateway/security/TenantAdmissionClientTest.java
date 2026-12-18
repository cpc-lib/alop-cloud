package com.company.alop.gateway.security;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

class TenantAdmissionClientTest {
    @Test
    void verifiesActiveTenantWithoutAuthorizationHeaderOrRetry() {
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<ClientRequest> captured = new AtomicReference<>();
        WebClient webClient = WebClient.builder()
                .baseUrl("https://tenant.internal:8443")
                .exchangeFunction(req -> {
                    calls.incrementAndGet();
                    captured.set(req);
                    return Mono.just(jsonResponse(HttpStatus.OK,
                            "{\"tenantId\":100,\"status\":\"ACTIVE\",\"acceptsBusinessTraffic\":true}"));
                })
                .build();
        TenantAdmissionClient client = new TenantAdmissionClient(webClient, Duration.ofMillis(500), 128);

        assertDoesNotThrow(() -> client.verifyActive(100L).block());
        assertEquals(1, calls.get());
        assertEquals(HttpMethod.POST, captured.get().method());
        assertEquals("/internal/tenant/v1/admission/verify", captured.get().url().getPath());
        assertEquals("100", captured.get().headers().getFirst("X-Selected-Tenant-Id"));
        assertNull(captured.get().headers().getFirst(HttpHeaders.AUTHORIZATION));
    }

    @Test
    void maps403And404ToTenantDisabledAndOtherErrorsOrMalformed200ToUnavailableWithoutRetry() {
        for (HttpStatus deniedStatus : new HttpStatus[] {HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND}) {
            AtomicInteger calls = new AtomicInteger();
            TenantAdmissionClient client = new TenantAdmissionClient(
                    WebClient.builder().baseUrl("https://tenant.internal:8443").exchangeFunction(req -> {
                        calls.incrementAndGet();
                        return Mono.just(jsonResponse(deniedStatus, "{\"code\":\"TENANT_DISABLED\"}"));
                    }).build(), Duration.ofMillis(500), 128);
            BusinessException ex = assertThrows(BusinessException.class, () -> client.verifyActive(100L).block());
            assertEquals(CommonErrors.TENANT_DISABLED, ex.error());
            assertEquals(1, calls.get());
        }

        // 400, 503, timeout, empty 200, acceptsBusinessTraffic=false, status!=ACTIVE, mismatched tenantId -> 503.
        for (ClientResponse badResponse : new ClientResponse[] {
                jsonResponse(HttpStatus.BAD_REQUEST, "{\"code\":\"TENANT_INVALID_REQUEST\"}"),
                jsonResponse(HttpStatus.SERVICE_UNAVAILABLE, "{\"code\":\"TENANT_UNAVAILABLE\"}"),
                ClientResponse.create(HttpStatus.OK).build(),
                jsonResponse(HttpStatus.OK, "{\"tenantId\":100,\"status\":\"ACTIVE\",\"acceptsBusinessTraffic\":false}"),
                jsonResponse(HttpStatus.OK, "{\"tenantId\":100,\"status\":\"SUSPENDED\",\"acceptsBusinessTraffic\":true}"),
                jsonResponse(HttpStatus.OK, "{\"tenantId\":200,\"status\":\"ACTIVE\",\"acceptsBusinessTraffic\":true}")
        }) {
            AtomicInteger calls = new AtomicInteger();
            TenantAdmissionClient client = new TenantAdmissionClient(
                    WebClient.builder().baseUrl("https://tenant.internal:8443").exchangeFunction(req -> {
                        calls.incrementAndGet();
                        return Mono.just(badResponse);
                    }).build(), Duration.ofMillis(500), 128);
            assertThrows(GatewayTenantUnavailableException.class, () -> client.verifyActive(100L).block());
            assertEquals(1, calls.get());
        }

        AtomicInteger slowCalls = new AtomicInteger();
        TenantAdmissionClient slowClient = new TenantAdmissionClient(
                WebClient.builder().baseUrl("https://tenant.internal:8443").exchangeFunction(req -> {
                    slowCalls.incrementAndGet();
                    return Mono.delay(Duration.ofMillis(200))
                            .map(ignored -> jsonResponse(HttpStatus.OK,
                                    "{\"tenantId\":100,\"status\":\"ACTIVE\",\"acceptsBusinessTraffic\":true}"));
                }).build(), Duration.ofMillis(40), 128);
        assertThrows(GatewayTenantUnavailableException.class, () -> slowClient.verifyActive(100L).block());
        assertEquals(1, slowCalls.get());
    }

    @Test
    void enforcesMaxInFlightCapAndReleasesPermitOnCompletionCancelTimeoutErrorsAndSyncThrow() {
        Sinks.One<ClientResponse> gate = Sinks.one();
        AtomicInteger calls = new AtomicInteger();
        TenantAdmissionClient client = new TenantAdmissionClient(
                WebClient.builder().baseUrl("https://tenant.internal:8443").exchangeFunction(req -> {
                    int n = calls.incrementAndGet();
                    return n == 1 ? gate.asMono()
                            : Mono.just(jsonResponse(HttpStatus.OK,
                                    "{\"tenantId\":100,\"status\":\"ACTIVE\",\"acceptsBusinessTraffic\":true}"));
                }).build(), Duration.ofSeconds(5), 1);

        var first = client.verifyActive(100L).subscribe();
        assertThrows(GatewayTenantUnavailableException.class, () -> client.verifyActive(100L).block());
        assertEquals(1, calls.get());
        // Cancel in-flight subscription -> permit released.
        first.dispose();
        assertDoesNotThrow(() -> client.verifyActive(100L).block());
        assertEquals(2, calls.get());

        // Timeout, 403, 404, 400, 503, sync throw each release permit exactly once.
        AtomicInteger step = new AtomicInteger();
        TenantAdmissionClient errorClient = new TenantAdmissionClient(
                WebClient.builder().baseUrl("https://tenant.internal:8443").exchangeFunction(req -> switch (step.incrementAndGet()) {
                    case 1 -> Mono.delay(Duration.ofMillis(200))
                            .map(ignored -> jsonResponse(HttpStatus.OK, "{\"tenantId\":100,\"status\":\"ACTIVE\",\"acceptsBusinessTraffic\":true}"));
                    case 2 -> Mono.just(jsonResponse(HttpStatus.FORBIDDEN, "{\"code\":\"TENANT_DISABLED\"}"));
                    case 3 -> Mono.just(jsonResponse(HttpStatus.NOT_FOUND, "{\"code\":\"TENANT_NOT_FOUND\"}"));
                    case 4 -> Mono.just(jsonResponse(HttpStatus.BAD_REQUEST, "{\"code\":\"TENANT_INVALID_REQUEST\"}"));
                    case 5 -> Mono.just(jsonResponse(HttpStatus.SERVICE_UNAVAILABLE, "{\"code\":\"TENANT_UNAVAILABLE\"}"));
                    case 6 -> throw new IllegalStateException("sync throw");
                    default -> Mono.just(jsonResponse(HttpStatus.OK, "{\"tenantId\":100,\"status\":\"ACTIVE\",\"acceptsBusinessTraffic\":true}"));
                }).build(), Duration.ofMillis(40), 1);

        assertThrows(GatewayTenantUnavailableException.class, () -> errorClient.verifyActive(100L).block());
        assertThrows(BusinessException.class, () -> errorClient.verifyActive(100L).block());
        assertThrows(BusinessException.class, () -> errorClient.verifyActive(100L).block());
        assertThrows(GatewayTenantUnavailableException.class, () -> errorClient.verifyActive(100L).block());
        assertThrows(GatewayTenantUnavailableException.class, () -> errorClient.verifyActive(100L).block());
        assertThrows(GatewayTenantUnavailableException.class, () -> errorClient.verifyActive(100L).block());
        assertDoesNotThrow(() -> errorClient.verifyActive(100L).block());
        assertEquals(7, step.get());
    }

    private static ClientResponse jsonResponse(HttpStatus status, String json) {
        return ClientResponse.create(status)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body(json)
                .build();
    }
}
