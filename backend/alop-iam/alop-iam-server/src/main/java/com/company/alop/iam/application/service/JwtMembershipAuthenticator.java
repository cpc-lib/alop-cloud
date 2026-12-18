package com.company.alop.iam.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import java.net.URL;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * Independently revalidates RS256 tenant-scoped access tokens in IAM and verifies
 * live ACTIVE user/membership alignment against {@link MembershipAuthority}.
 */
public final class JwtMembershipAuthenticator {
    private static final String REQUIRED_ALG = "RS256";

    private final JwtDecoder jwtDecoder;
    private final MembershipAuthority authority;
    private final String expectedIssuer;
    private final String expectedAudience;
    private final Clock clock;
    private final AuthSessionStore sessionStore;
    private final boolean requireSessionJti;

    public JwtMembershipAuthenticator(JwtDecoder jwtDecoder, MembershipAuthority authority,
            String expectedIssuer, String expectedAudience, Clock clock) {
        this(jwtDecoder, authority, expectedIssuer, expectedAudience, clock, null, false);
    }

    public JwtMembershipAuthenticator(JwtDecoder jwtDecoder, MembershipAuthority authority,
            String expectedIssuer, String expectedAudience, Clock clock,
            AuthSessionStore sessionStore, boolean requireSessionJti) {
        this.jwtDecoder = Objects.requireNonNull(jwtDecoder, "jwtDecoder");
        this.authority = Objects.requireNonNull(authority, "authority");
        if (expectedIssuer == null || expectedIssuer.isBlank()) {
            throw new IllegalArgumentException("Expected JWT issuer is required");
        }
        if (expectedAudience == null || expectedAudience.isBlank()) {
            throw new IllegalArgumentException("Expected JWT audience is required");
        }
        this.expectedIssuer = expectedIssuer;
        this.expectedAudience = expectedAudience;
        this.clock = Objects.requireNonNull(clock, "clock");
        this.sessionStore = sessionStore;
        this.requireSessionJti = requireSessionJti;
    }

    public TenantContext authenticate(String accessToken, long selectedTenantId) throws SQLException {
        if (accessToken == null || accessToken.isBlank() || selectedTenantId <= 0) {
            throw invalidContext();
        }
        Jwt jwt;
        try {
            jwt = jwtDecoder.decode(accessToken);
        } catch (JwtException failure) {
            throw invalidContext();
        }
        if (jwt == null || !REQUIRED_ALG.equals(jwt.getHeaders().get("alg"))) {
            throw invalidContext();
        }
        Map<String, Object> claims = jwt.getClaims();
        if (claims == null) {
            throw invalidContext();
        }
        Object rawIssuer = claims.get("iss");
        if (!(rawIssuer instanceof String || rawIssuer instanceof URL)
                || !expectedIssuer.equals(rawIssuer.toString())) {
            throw invalidContext();
        }
        if (!hasExpectedAudience(claims.get("aud"), expectedAudience)) {
            throw invalidContext();
        }
        Instant now = clock.instant();
        Instant expiresAt = claims.containsKey("exp")
                ? requiredInstant(claims.get("exp"))
                : jwt.getExpiresAt();
        if (expiresAt == null || !expiresAt.isAfter(now)) {
            throw invalidContext();
        }
        if (claims.containsKey("nbf")) {
            Instant notBefore = requiredInstant(claims.get("nbf"));
            if (notBefore.isAfter(now)) {
                throw invalidContext();
            }
        }
        if (claims.containsKey("iat")) {
            Instant issuedAt = requiredInstant(claims.get("iat"));
            if (issuedAt.isAfter(now)) {
                throw invalidContext();
            }
        }
        long userId = parsePositiveStringId(claims.get("sub"));
        long tokenTenantId = parsePositiveClaimId(claims.get("tenantId"));
        long membershipId = parsePositiveClaimId(claims.get("membershipId"));

        if (tokenTenantId != selectedTenantId) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        if (sessionStore != null) {
            Object rawJti = claims.get("jti");
            if (rawJti instanceof String jti && !jti.isBlank()) {
                AuthSession session = sessionStore.find(jti).orElseThrow(JwtMembershipAuthenticator::invalidContext);
                if (session.userId() != userId || session.tenantId() != selectedTenantId
                        || session.membershipId() != membershipId
                        || (session.expiresAt() != null && !session.expiresAt().isAfter(now))) {
                    throw invalidContext();
                }
            } else if (requireSessionJti) {
                throw invalidContext();
            }
        }
        TenantContext verified = authority.verify(userId, selectedTenantId, membershipId);
        if (verified == null || verified.userId() != userId
                || verified.tenantId() != selectedTenantId
                || verified.membershipId() != membershipId) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        return verified;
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
        throw invalidContext();
    }

    private static long parsePositiveStringId(Object raw) {
        if (!(raw instanceof String text) || !text.matches("[1-9][0-9]*")) {
            throw invalidContext();
        }
        try {
            long value = Long.parseLong(text);
            if (value <= 0) {
                throw invalidContext();
            }
            return value;
        } catch (NumberFormatException invalid) {
            throw invalidContext();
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
        throw invalidContext();
    }

    private static BusinessException invalidContext() {
        return new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
}
