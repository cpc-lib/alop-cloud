package com.company.alop.gateway.security;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Fail-closed Gateway admission filter.
 * Sanitizes spoofable identity headers before any routing, verifies RS256 JWTs locally,
 * executes live IAM membership and Tenant ACTIVE admission checks in parallel with
 * deterministic IAM-first precedence, and attaches minimal {@link TenantContext}
 * exclusively as an exchange attribute.
 */
public final class GatewayJwtTenantFilter implements GlobalFilter, Ordered {
    public static final String TENANT_CONTEXT_ATTRIBUTE = TenantContext.class.getName();

    private static final String REQUIRED_ALG = "RS256";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String SESSION_COOKIE = "alop_session";
    private static final String CSRF_COOKIE = "alop_csrf";
    private static final String CSRF_HEADER = "X-CSRF-Token";
    private static final Set<HttpMethod> STATE_CHANGING_METHODS = Set.of(
            HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE);
    private static final String TENANT_HEADER = "X-Tenant-Id";
    private static final String ALOP_HEADER_PREFIX = "X-Alop-";
    private static final int MAX_TOKEN_LENGTH = 8192;

    private final ReactiveJwtDecoder jwtDecoder;
    private final GatewayMembershipAuthority membershipAuthority;
    private final GatewayTenantAdmissionAuthority tenantAdmissionAuthority;
    private final String expectedIssuer;
    private final String expectedAudience;
    private final Clock clock;
    private final GatewayAuthRoutePolicy routePolicy;
    private final GatewayAuthRoutePolicy tenantBypassPolicy;
    private final MeterRegistry meterRegistry;

    public GatewayJwtTenantFilter(ReactiveJwtDecoder jwtDecoder,
            GatewayMembershipAuthority membershipAuthority,
            GatewayTenantAdmissionAuthority tenantAdmissionAuthority,
            String expectedIssuer,
            String expectedAudience,
            Clock clock,
            GatewayAuthRoutePolicy routePolicy,
            GatewayAuthRoutePolicy tenantBypassPolicy) {
        this(jwtDecoder, membershipAuthority, tenantAdmissionAuthority, expectedIssuer, expectedAudience,
                clock, routePolicy, tenantBypassPolicy, null);
    }

    public GatewayJwtTenantFilter(ReactiveJwtDecoder jwtDecoder,
            GatewayMembershipAuthority membershipAuthority,
            GatewayTenantAdmissionAuthority tenantAdmissionAuthority,
            String expectedIssuer,
            String expectedAudience,
            Clock clock,
            GatewayAuthRoutePolicy routePolicy,
            GatewayAuthRoutePolicy tenantBypassPolicy,
            MeterRegistry meterRegistry) {
        this.jwtDecoder = Objects.requireNonNull(jwtDecoder, "jwtDecoder");
        this.membershipAuthority = Objects.requireNonNull(membershipAuthority, "membershipAuthority");
        this.tenantAdmissionAuthority = Objects.requireNonNull(tenantAdmissionAuthority, "tenantAdmissionAuthority");
        if (expectedIssuer == null || expectedIssuer.isBlank()) {
            throw new IllegalArgumentException("expectedIssuer is required");
        }
        if (expectedAudience == null || expectedAudience.isBlank()) {
            throw new IllegalArgumentException("expectedAudience is required");
        }
        this.expectedIssuer = expectedIssuer;
        this.expectedAudience = expectedAudience;
        this.clock = Objects.requireNonNull(clock, "clock");
        this.routePolicy = Objects.requireNonNull(routePolicy, "routePolicy");
        this.tenantBypassPolicy = Objects.requireNonNull(tenantBypassPolicy, "tenantBypassPolicy");
        this.meterRegistry = meterRegistry;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerWebExchange sanitizedExchange = sanitizeExchange(exchange);
        String rawPath = sanitizedExchange.getRequest().getURI().getRawPath();
        String appPath = sanitizedExchange.getRequest().getPath().pathWithinApplication().value();
        boolean normalizedMatch = rawPath != null && rawPath.equals(appPath);
        if (normalizedMatch && routePolicy.isPublic(rawPath)) {
            recordAuthRequest("public", "none");
            return chain.filter(sanitizedExchange);
        }

        String token = extractBearerToken(sanitizedExchange.getRequest().getHeaders());
        boolean fromCookie = false;
        if (token == null) {
            token = extractSingleCookie(sanitizedExchange.getRequest(), SESSION_COOKIE);
            fromCookie = token != null;
        }
        long selectedTenantId = extractSelectedTenantId(sanitizedExchange.getRequest().getHeaders());
        if (token == null || selectedTenantId <= 0) {
            recordAuthRequest("rejected", "missing_context");
            return writeJsonError(sanitizedExchange, HttpStatus.UNAUTHORIZED, CommonErrors.TENANT_CONTEXT_REQUIRED.code());
        }
        if (fromCookie && isStateChanging(sanitizedExchange.getRequest().getMethod())
                && !csrfMatches(sanitizedExchange.getRequest())) {
            recordAuthRequest("rejected", "csrf_invalid");
            return writeJsonError(sanitizedExchange, HttpStatus.FORBIDDEN, "CSRF_TOKEN_INVALID");
        }
        final ServerWebExchange downstreamExchange = fromCookie
                ? sanitizedExchange.mutate()
                        .request(sanitizedExchange.getRequest().mutate()
                                .header(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + token).build())
                        .build()
                : sanitizedExchange;

        boolean bypassTenantAdmission = normalizedMatch && tenantBypassPolicy.isPublic(rawPath);
        Timer.Sample sample = meterRegistry == null ? null : Timer.start(meterRegistry);
        return authenticateAndVerify(token, selectedTenantId, bypassTenantAdmission)
                .flatMap(outcome -> {
                    if (outcome.tenantContext() != null) {
                        recordAuthOutcome(sample, "admitted", "none");
                        downstreamExchange.getAttributes().put(TENANT_CONTEXT_ATTRIBUTE, outcome.tenantContext());
                        return chain.filter(downstreamExchange);
                    }
                    recordAuthOutcome(sample, "rejected", classifyReason(outcome.error()));
                    return writeMappedError(downstreamExchange, outcome.error());
                });
    }

    private Mono<AuthOutcome> authenticateAndVerify(String token, long selectedTenantId, boolean bypassTenantAdmission) {
        return Mono.defer(() -> jwtDecoder.decode(token))
                .switchIfEmpty(Mono.error(new GatewayMembershipAuthenticationException()))
                .flatMap(jwt -> {
                    VerifiedClaims claims = validateJwtClaims(jwt, selectedTenantId);
                    Mono<AuthOutcome> iamOutcome = verifyIamOutcome(jwt, selectedTenantId, claims);
                    if (bypassTenantAdmission) {
                        return iamOutcome;
                    }
                    Mono<TenantOutcome> tenantOutcome = verifyTenantOutcome(selectedTenantId);
                    return Mono.zip(iamOutcome, tenantOutcome)
                            .map(tuple -> resolveParallelOutcome(tuple.getT1(), tuple.getT2()));
                })
                .onErrorResume(error -> Mono.just(AuthOutcome.rejected(error)));
    }

    private Mono<AuthOutcome> verifyIamOutcome(Jwt jwt, long selectedTenantId, VerifiedClaims claims) {
        return Mono.defer(() -> membershipAuthority.verify(jwt, selectedTenantId))
                .switchIfEmpty(Mono.error(new GatewayIamUnavailableException()))
                .map(verified -> {
                    if (verified.userId() != claims.userId()
                            || verified.tenantId() != selectedTenantId
                            || verified.membershipId() != claims.membershipId()) {
                        throw new GatewayIamUnavailableException();
                    }
                    return AuthOutcome.admitted(verified);
                })
                .onErrorResume(error -> Mono.just(AuthOutcome.rejected(error)));
    }

    private Mono<TenantOutcome> verifyTenantOutcome(long selectedTenantId) {
        return Mono.defer(() -> tenantAdmissionAuthority.verifyActive(selectedTenantId))
                .thenReturn(TenantOutcome.active())
                .onErrorResume(error -> Mono.just(TenantOutcome.rejected(error)));
    }

    /**
     * Deterministic security precedence: IAM authentication/membership errors (401/403/503)
     * always take precedence over Tenant lifecycle status errors (403 TENANT_DISABLED / 503),
     * preventing unauthorized callers from probing whether a tenant is suspended or terminated.
     */
    private static AuthOutcome resolveParallelOutcome(AuthOutcome iamOutcome, TenantOutcome tenantOutcome) {
        if (iamOutcome.tenantContext() == null) {
            return iamOutcome;
        }
        if (tenantOutcome.error() != null) {
            return AuthOutcome.rejected(tenantOutcome.error());
        }
        return iamOutcome;
    }

    private VerifiedClaims validateJwtClaims(Jwt jwt, long selectedTenantId) {
        if (jwt == null || !REQUIRED_ALG.equals(jwt.getHeaders().get("alg"))) {
            throw new GatewayMembershipAuthenticationException();
        }
        Map<String, Object> claims = jwt.getClaims();
        if (claims == null) {
            throw new GatewayMembershipAuthenticationException();
        }
        Object rawIssuer = claims.get("iss");
        if (!(rawIssuer instanceof String || rawIssuer instanceof URL)
                || !expectedIssuer.equals(rawIssuer.toString())) {
            throw new GatewayMembershipAuthenticationException();
        }
        if (!hasExpectedAudience(claims.get("aud"), expectedAudience)) {
            throw new GatewayMembershipAuthenticationException();
        }
        Instant now = clock.instant();
        Instant expiresAt = claims.containsKey("exp")
                ? requiredInstant(claims.get("exp"))
                : jwt.getExpiresAt();
        if (expiresAt == null || !expiresAt.isAfter(now)) {
            throw new GatewayMembershipAuthenticationException();
        }
        if (claims.containsKey("nbf")) {
            Instant notBefore = requiredInstant(claims.get("nbf"));
            if (notBefore.isAfter(now)) {
                throw new GatewayMembershipAuthenticationException();
            }
        }
        if (claims.containsKey("iat")) {
            Instant issuedAt = requiredInstant(claims.get("iat"));
            if (issuedAt.isAfter(now)) {
                throw new GatewayMembershipAuthenticationException();
            }
        }
        long userId = parsePositiveStringId(claims.get("sub"));
        long tokenTenantId = parsePositiveClaimId(claims.get("tenantId"));
        long membershipId = parsePositiveClaimId(claims.get("membershipId"));
        if (tokenTenantId != selectedTenantId) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        return new VerifiedClaims(userId, membershipId);
    }

    private static ServerWebExchange sanitizeExchange(ServerWebExchange exchange) {
        ServerHttpRequest sanitizedRequest = exchange.getRequest().mutate()
                .headers(headers -> {
                    List<String> toRemove = new ArrayList<>();
                    for (String name : headers.keySet()) {
                        if (isSpoofableIdentityHeader(name)) {
                            toRemove.add(name);
                        }
                    }
                    for (String name : toRemove) {
                        headers.remove(name);
                    }
                })
                .build();
        ServerWebExchange sanitizedExchange = exchange.mutate().request(sanitizedRequest).build();
        sanitizedExchange.getAttributes().remove(TENANT_CONTEXT_ATTRIBUTE);
        return sanitizedExchange;
    }

    private static boolean isSpoofableIdentityHeader(String name) {
        if (name == null) {
            return false;
        }
        return name.equalsIgnoreCase("X-User-Id")
                || name.equalsIgnoreCase("X-Membership-Id")
                || name.regionMatches(true, 0, ALOP_HEADER_PREFIX, 0, ALOP_HEADER_PREFIX.length());
    }

    private static String extractSingleCookie(ServerHttpRequest request, String name) {
        List<HttpCookie> cookies = request.getCookies().get(name);
        if (cookies == null || cookies.size() != 1) {
            return null;
        }
        String value = cookies.get(0).getValue();
        if (value == null || value.isEmpty() || value.length() > MAX_TOKEN_LENGTH) {
            return null;
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < 0x21 || ch > 0x7E) {
                return null;
            }
        }
        return value;
    }

    private static boolean isStateChanging(HttpMethod method) {
        return method != null && STATE_CHANGING_METHODS.contains(method);
    }

    private static boolean csrfMatches(ServerHttpRequest request) {
        String cookieVal = extractSingleCookie(request, CSRF_COOKIE);
        List<String> headerVals = request.getHeaders().get(CSRF_HEADER);
        if (cookieVal == null || headerVals == null || headerVals.size() != 1 || headerVals.get(0) == null) {
            return false;
        }
        return MessageDigest.isEqual(
                cookieVal.getBytes(StandardCharsets.UTF_8),
                headerVals.get(0).trim().getBytes(StandardCharsets.UTF_8));
    }

    private static String extractBearerToken(HttpHeaders headers) {
        List<String> values = headers.get(HttpHeaders.AUTHORIZATION);
        if (values == null || values.size() != 1) {
            return null;
        }
        String authorization = values.get(0);
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
            return null;
        }
        String token = authorization.substring(BEARER_PREFIX.length());
        if (token.isEmpty() || token.length() > MAX_TOKEN_LENGTH) {
            return null;
        }
        for (int i = 0; i < token.length(); i++) {
            char ch = token.charAt(i);
            if (ch < 0x21 || ch > 0x7E) {
                return null;
            }
        }
        return token;
    }

    private static long extractSelectedTenantId(HttpHeaders headers) {
        List<String> values = headers.get(TENANT_HEADER);
        if (values == null || values.size() != 1) {
            return -1L;
        }
        String raw = values.get(0);
        if (raw == null || !raw.matches("[1-9][0-9]*")) {
            return -1L;
        }
        try {
            long value = Long.parseLong(raw);
            return value > 0 ? value : -1L;
        } catch (NumberFormatException invalid) {
            return -1L;
        }
    }

    private void recordAuthRequest(String outcome, String reason) {
        if (meterRegistry != null) {
            meterRegistry.counter("alop.gateway.auth.requests", "outcome", outcome, "reason", reason).increment();
        }
    }

    private void recordAuthOutcome(Timer.Sample sample, String outcome, String reason) {
        if (meterRegistry != null) {
            recordAuthRequest(outcome, reason);
            if (sample != null) {
                sample.stop(meterRegistry.timer("alop.gateway.auth.duration", "outcome", outcome));
            }
        }
    }

    private static String classifyReason(Throwable error) {
        if (error instanceof JwtException || error instanceof GatewayMembershipAuthenticationException) {
            return "invalid_jwt";
        }
        if (error instanceof BusinessException business) {
            String code = business.error().code();
            if ("TENANT_DISABLED".equals(code)) {
                return "tenant_disabled";
            }
            if (CommonErrors.TENANT_ACCESS_DENIED.code().equals(code)) {
                return "tenant_access_denied";
            }
            return "business_denied";
        }
        if (error instanceof GatewayTenantUnavailableException) {
            return "tenant_unavailable";
        }
        return "iam_unavailable";
    }

    private static Mono<Void> writeMappedError(ServerWebExchange exchange, Throwable error) {
        if (error instanceof JwtException || error instanceof GatewayMembershipAuthenticationException) {
            return writeJsonError(exchange, HttpStatus.UNAUTHORIZED, CommonErrors.TENANT_CONTEXT_REQUIRED.code());
        }
        if (error instanceof BusinessException business) {
            return writeJsonError(exchange,
                    HttpStatusCode.valueOf(business.error().httpStatus()),
                    business.error().code());
        }
        if (error instanceof GatewayTenantUnavailableException) {
            return writeJsonError(exchange, HttpStatus.SERVICE_UNAVAILABLE, "TENANT_UNAVAILABLE");
        }
        return writeJsonError(exchange, HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE");
    }

    private static Mono<Void> writeJsonError(ServerWebExchange exchange, HttpStatusCode status, String code) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String safeCode = sanitizeCode(code);
        byte[] body = ("{\"code\":\"" + safeCode + "\"}").getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = response.bufferFactory().wrap(body);
        return response.writeWith(Mono.just(buffer));
    }

    private static String sanitizeCode(String code) {
        if (code == null || !code.matches("[A-Z0-9_]+")) {
            return "IAM_UNAVAILABLE";
        }
        return code;
    }

    private static boolean hasExpectedAudience(Object rawAud, String expectedAudience) {
        if (rawAud instanceof String single) {
            return expectedAudience.equals(single);
        }
        if (rawAud instanceof Collection<?> list) {
            for (Object item : list) {
                if (item instanceof String text && expectedAudience.equals(text)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Instant requiredInstant(Object rawClaim) {
        if (rawClaim instanceof Instant instant) {
            return instant;
        }
        throw new GatewayMembershipAuthenticationException();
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

    private record VerifiedClaims(long userId, long membershipId) {
    }

    private record AuthOutcome(TenantContext tenantContext, Throwable error) {
        static AuthOutcome admitted(TenantContext tenantContext) {
            return new AuthOutcome(tenantContext, null);
        }

        static AuthOutcome rejected(Throwable error) {
            return new AuthOutcome(null, error);
        }
    }

    private record TenantOutcome(Throwable error) {
        static TenantOutcome active() {
            return new TenantOutcome(null);
        }

        static TenantOutcome rejected(Throwable error) {
            return new TenantOutcome(error);
        }
    }
}
