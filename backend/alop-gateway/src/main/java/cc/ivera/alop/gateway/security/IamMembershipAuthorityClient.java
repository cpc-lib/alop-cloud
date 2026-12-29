package cc.ivera.alop.gateway.security;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.iam.api.dto.MembershipVerificationResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

/**
 * Bounded, fail-closed WebClient adapter calling IAM's internal membership verification endpoint.
 * Enforces an upper bound on in-flight verifications, a hard response timeout, zero retries, and no positive cache.
 */
public final class IamMembershipAuthorityClient implements GatewayMembershipAuthority {
    static final String VERIFY_PATH = "/internal/iam/v1/membership/verify";
    static final String SELECTED_TENANT_HEADER = "X-Selected-Tenant-Id";
    static final String TENANT_HEADER = "X-Tenant-Id";
    static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

    private final WebClient webClient;
    private final Duration timeout;
    private final int maxInFlight;
    private final String internalToken;
    private final AtomicInteger inFlight = new AtomicInteger();

    public IamMembershipAuthorityClient(WebClient webClient, Duration timeout, int maxInFlight) {
        this(webClient, timeout, maxInFlight, null);
    }

    public IamMembershipAuthorityClient(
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
    public Mono<TenantContext> verify(Jwt jwt, long selectedTenantId) {
        return Mono.defer(() -> {
            if (jwt == null || jwt.getTokenValue() == null || jwt.getTokenValue().isBlank()
                    || selectedTenantId <= 0) {
                return Mono.error(new GatewayMembershipAuthenticationException());
            }
            Map<String, Object> claims = jwt.getClaims();
            if (claims == null) {
                return Mono.error(new GatewayMembershipAuthenticationException());
            }
            long expectedUserId;
            long expectedTokenTenantId;
            long expectedMembershipId;
            try {
                expectedUserId = parsePositiveStringId(claims.get("sub"));
                expectedTokenTenantId = parsePositiveClaimId(claims.get("tenantId"));
                expectedMembershipId = parsePositiveClaimId(claims.get("membershipId"));
            } catch (GatewayMembershipAuthenticationException invalid) {
                return Mono.error(invalid);
            }
            if (expectedTokenTenantId != selectedTenantId) {
                return Mono.error(new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
            }
            if (!tryAcquirePermit()) {
                return Mono.error(new GatewayIamUnavailableException());
            }
            AtomicBoolean released = new AtomicBoolean(false);
            try {
                return webClient.post()
                        .uri(VERIFY_PATH)
                        .headers(headers -> {
                            headers.setBearerAuth(jwt.getTokenValue());
                            headers.set(SELECTED_TENANT_HEADER, Long.toString(selectedTenantId));
                            // InternalZoneGuardFilter requires a single positive X-Tenant-Id;
                            // the selected tenant is already verified against the JWT claim above.
                            headers.set(TENANT_HEADER, Long.toString(selectedTenantId));
                            if (!internalToken.isEmpty()) {
                                headers.set(INTERNAL_TOKEN_HEADER, internalToken);
                            }
                        })
                        .exchangeToMono(IamMembershipAuthorityClient::handleResponse)
                        .timeout(timeout)
                        .map(body -> toTenantContext(body, expectedUserId, selectedTenantId, expectedMembershipId))
                        .onErrorMap(IamMembershipAuthorityClient::mapFailure)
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

    private static Mono<MembershipVerificationResponse> handleResponse(ClientResponse response) {
        int status = response.statusCode().value();
        if (status == 401) {
            return response.releaseBody().onErrorComplete()
                    .then(Mono.error(new GatewayMembershipAuthenticationException()));
        }
        if (status == 403) {
            return response.releaseBody().onErrorComplete()
                    .then(Mono.error(new BusinessException(CommonErrors.TENANT_ACCESS_DENIED)));
        }
        if (status != 200) {
            return response.releaseBody().onErrorComplete()
                    .then(Mono.error(new GatewayIamUnavailableException()));
        }
        return response.bodyToMono(MembershipVerificationResponse.class)
                .switchIfEmpty(Mono.error(new GatewayIamUnavailableException()));
    }

    private static TenantContext toTenantContext(MembershipVerificationResponse body,
            long expectedUserId, long selectedTenantId, long expectedMembershipId) {
        if (body == null
                || body.getUserId() <= 0
                || body.getTenantId() <= 0
                || body.getMembershipId() <= 0
                || body.getUserId() != expectedUserId
                || body.getTenantId() != selectedTenantId
                || body.getMembershipId() != expectedMembershipId) {
            throw new GatewayIamUnavailableException();
        }
        return new TenantContext(body.getTenantId(), body.getMembershipId(), body.getUserId());
    }

    private static Throwable mapFailure(Throwable error) {
        if (error instanceof GatewayMembershipAuthenticationException
                || error instanceof BusinessException
                || error instanceof GatewayIamUnavailableException) {
            return error;
        }
        return new GatewayIamUnavailableException(error);
    }

    private static long parsePositiveStringId(Object raw) {
        if (!(raw instanceof String text) || !text.matches("[1-9][0-9]*")) {
            throw new GatewayMembershipAuthenticationException();
        }
        try {
            long value = Long.parseLong(text);
            if (value <= 0) {
                throw new GatewayMembershipAuthenticationException();
            }
            return value;
        } catch (NumberFormatException invalid) {
            throw new GatewayMembershipAuthenticationException();
        }
    }

    private static long parsePositiveClaimId(Object raw) {
        if (raw instanceof Long number && number > 0) {
            return number;
        }
        if (raw instanceof Integer number && number > 0) {
            return number.longValue();
        }
        if (raw instanceof String text) {
            return parsePositiveStringId(text);
        }
        throw new GatewayMembershipAuthenticationException();
    }
}
