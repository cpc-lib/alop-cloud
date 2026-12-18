package com.company.alop.iam.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.net.URL;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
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
        Object rawIssuer = jwt.getClaims().get("iss");
        if (!(rawIssuer instanceof String || rawIssuer instanceof URL)
                || !expectedIssuer.equals(rawIssuer.toString())) {
            throw invalidContext();
        }
        List<String> audience = jwt.getAudience();
        if (audience == null || !audience.contains(expectedAudience)) {
            throw invalidContext();
        }
        Instant now = clock.instant();
        Instant expiresAt = jwt.getExpiresAt();
        if (expiresAt == null || !expiresAt.isAfter(now)) {
            throw invalidContext();
        }
        Instant notBefore = jwt.getNotBefore();
        if (notBefore != null && notBefore.isAfter(now)) {
            throw invalidContext();
        }
        Instant issuedAt = jwt.getIssuedAt();
        if (issuedAt != null && issuedAt.isAfter(now)) {
            throw invalidContext();
        }
        long userId = parsePositiveSubject(jwt.getSubject());
        authority.requirePermission(userId, permissionCode);
        return new PlatformAuthorizationDecision(userId, permissionCode);
    }

    private static long parsePositiveSubject(String subject) {
        if (subject == null || !subject.matches("[1-9][0-9]*")) {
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
