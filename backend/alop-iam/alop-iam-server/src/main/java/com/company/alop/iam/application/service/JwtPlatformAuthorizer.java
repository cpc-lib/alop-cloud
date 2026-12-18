package com.company.alop.iam.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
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
 * Validates RS256 platform JWTs without requiring tenant claims, then verifies the
 * live active platform RBAC chain through IAM's independent platform authority.
 */
public final class JwtPlatformAuthorizer implements PlatformAuthorizationService {
    private static final String REQUIRED_ALG = "RS256";

    private final JwtDecoder jwtDecoder;
    private final PlatformAuthorizationAuthority authority;
    private final String expectedIssuer;
    private final String expectedAudience;
    private final Clock clock;

    public JwtPlatformAuthorizer(JwtDecoder jwtDecoder, PlatformAuthorizationAuthority authority,
            String expectedIssuer, String expectedAudience, Clock clock) {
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
    }

    @Override
    public PlatformAuthorizationDecision authorize(String accessToken, String permissionCode)
            throws SQLException {
        if (accessToken == null || accessToken.isBlank()
                || permissionCode == null || permissionCode.isBlank()) {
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
        long userId = parsePositiveSubject(claims.get("sub"));
        authority.requirePermission(userId, permissionCode);
        return new PlatformAuthorizationDecision(userId, permissionCode);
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

    private static long parsePositiveSubject(Object rawSubject) {
        if (!(rawSubject instanceof String subject) || !subject.matches("[1-9][0-9]*")) {
            throw invalidContext();
        }
        try {
            long userId = Long.parseLong(subject);
            if (userId <= 0) {
                throw invalidContext();
            }
            return userId;
        } catch (NumberFormatException invalid) {
            throw invalidContext();
        }
    }

    private static BusinessException invalidContext() {
        return new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
}
