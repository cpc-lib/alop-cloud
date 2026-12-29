package cc.ivera.alop.gateway.security;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.tenant.api.dto.TenantAdmissionResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

/**
 * Bounded, fail-closed WebClient adapter calling alop-tenant's internal live admission endpoint.
 * Transmits only X-Selected-Tenant-Id over mTLS (never user JWTs), with bounded concurrency,
 * a hard timeout, zero retries, and zero positive caching.
 */
public final class TenantAdmissionClient implements GatewayTenantAdmissionAuthority {
    static final String VERIFY_PATH = "/internal/tenant/v1/admission/verify";
    static final String SELECTED_TENANT_HEADER = "X-Selected-Tenant-Id";
    static final String TENANT_HEADER = "X-Tenant-Id";
    static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

    private final WebClient webClient;
    private final Duration timeout;
    private final int maxInFlight;
    private final String internalToken;
    private final AtomicInteger inFlight = new AtomicInteger();

    public TenantAdmissionClient(WebClient webClient, Duration timeout, int maxInFlight) {
        this(webClient, timeout, maxInFlight, null);
    }

    public TenantAdmissionClient(
            WebClient webClient, Duration timeout, int maxInFlight, String internalToken) {
        this.webClient = Objects.requireNonNull(webClient, "webClient");
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        if (maxInFlight < 1 || maxInFlight > 1024) {
            throw new IllegalArgumentException("maxInFlight must be between 1 and 1024");
        }
        this.timeout = timeout;
        this.maxInFlight = maxInFlight;
        this.internalToken = internalToken == null ? "" : internalToken.trim();
    }

    @Override
    public Mono<Void> verifyActive(long selectedTenantId) {
        return Mono.defer(() -> {
            if (selectedTenantId <= 0) {
                return Mono.error(new BusinessException(CommonErrors.TENANT_DISABLED));
            }
            if (!tryAcquirePermit()) {
                return Mono.error(new GatewayTenantUnavailableException());
            }
            AtomicBoolean released = new AtomicBoolean(false);
            try {
                return webClient.post()
                        .uri(VERIFY_PATH)
                        .header(SELECTED_TENANT_HEADER, Long.toString(selectedTenantId))
                        // InternalZoneGuardFilter requires a single positive X-Tenant-Id.
                        .header(TENANT_HEADER, Long.toString(selectedTenantId))
                        .headers(headers -> {
                            if (!internalToken.isEmpty()) {
                                headers.set(INTERNAL_TOKEN_HEADER, internalToken);
                            }
                        })
                        .exchangeToMono(TenantAdmissionClient::handleResponse)
                        .timeout(timeout)
                        .flatMap(body -> validateActiveResponse(body, selectedTenantId))
                        .onErrorMap(TenantAdmissionClient::mapFailure)
                        .doOnTerminate(() -> releasePermit(released))
                        .doFinally(ignored -> releasePermit(released));
            } catch (RuntimeException syncFailure) {
                releasePermit(released);
                return Mono.error(mapFailure(syncFailure));
            }
        });
    }

    private boolean tryAcquirePermit() {
        while (true) {
            int current = inFlight.get();
            if (current >= maxInFlight) {
                return false;
            }
            if (inFlight.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    private void releasePermit(AtomicBoolean released) {
        if (released.compareAndSet(false, true)) {
            inFlight.decrementAndGet();
        }
    }

    private static Mono<TenantAdmissionResponse> handleResponse(ClientResponse response) {
        int status = response.statusCode().value();
        if (status == 403 || status == 404) {
            return response.releaseBody().onErrorComplete()
                    .then(Mono.error(new BusinessException(CommonErrors.TENANT_DISABLED)));
        }
        if (status != 200) {
            return response.releaseBody().onErrorComplete()
                    .then(Mono.error(new GatewayTenantUnavailableException()));
        }
        return response.bodyToMono(TenantAdmissionResponse.class)
                .switchIfEmpty(Mono.error(new GatewayTenantUnavailableException()));
    }

    private static Mono<Void> validateActiveResponse(TenantAdmissionResponse body, long selectedTenantId) {
        if (body == null
                || body.getTenantId() != selectedTenantId
                || !"ACTIVE".equals(body.getStatus())
                || !body.isAcceptsBusinessTraffic()) {
            return Mono.error(new GatewayTenantUnavailableException());
        }
        return Mono.empty();
    }

    private static Throwable mapFailure(Throwable error) {
        if (error instanceof BusinessException || error instanceof GatewayTenantUnavailableException) {
            return error;
        }
        return new GatewayTenantUnavailableException(error);
    }
}
