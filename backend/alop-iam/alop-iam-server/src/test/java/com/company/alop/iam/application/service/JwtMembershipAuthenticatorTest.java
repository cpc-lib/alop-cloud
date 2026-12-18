package com.company.alop.iam.application.service;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

class JwtMembershipAuthenticatorTest {
    private static final Instant NOW = Instant.parse("2026-10-25T12:00:00Z");
    private static final String ISSUER = "https://iam.alop.internal";
    private static final String AUDIENCE = "alop-api";

    @Test
    void authenticatesValidRs256MembershipJwtAndReturnsVerifiedTenantContext() throws Exception {
        JwtMembershipAuthenticator authenticator = new JwtMembershipAuthenticator(
                token -> validJwt("RS256", "42", ISSUER, AUDIENCE, 100L, 1001L, NOW.minusSeconds(10), NOW.plusSeconds(300)),
                (userId, tenantId, membershipId) -> {
                    assertEquals(42L, userId);
                    assertEquals(100L, tenantId);
                    assertEquals(1001L, membershipId);
                    return new TenantContext(tenantId, membershipId, userId);
                },
                ISSUER, AUDIENCE, Clock.fixed(NOW, ZoneOffset.UTC));

        TenantContext ctx = authenticator.authenticate("signed-token", 100L);
        assertEquals(100L, ctx.tenantId());
        assertEquals(1001L, ctx.membershipId());
        assertEquals(42L, ctx.userId());
    }

    @Test
    void acceptsNumericStringTenantAndMembershipClaims() throws Exception {
        JwtMembershipAuthenticator authenticator = new JwtMembershipAuthenticator(
                token -> validJwt("RS256", "42", ISSUER, AUDIENCE, "100", "1001", NOW.minusSeconds(10), NOW.plusSeconds(300)),
                (u, t, m) -> new TenantContext(t, m, u),
                ISSUER, AUDIENCE, Clock.fixed(NOW, ZoneOffset.UTC));

        TenantContext ctx = authenticator.authenticate("signed-token", 100L);
        assertEquals(100L, ctx.tenantId());
        assertEquals(1001L, ctx.membershipId());
        assertEquals(42L, ctx.userId());
    }

    @Test
    void rejectsTenantClaimMismatchWith403BeforeQueryingAuthority() {
        AtomicInteger authorityCalls = new AtomicInteger();
        JwtMembershipAuthenticator authenticator = new JwtMembershipAuthenticator(
                token -> validJwt("RS256", "42", ISSUER, AUDIENCE, 100L, 1001L, NOW.minusSeconds(10), NOW.plusSeconds(300)),
                (u, t, m) -> {
                    authorityCalls.incrementAndGet();
                    return new TenantContext(t, m, u);
                },
                ISSUER, AUDIENCE, Clock.fixed(NOW, ZoneOffset.UTC));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> authenticator.authenticate("signed-token", 200L));
        assertEquals(CommonErrors.TENANT_ACCESS_DENIED, failure.error());
        assertEquals(0, authorityCalls.get());
    }

    @Test
    void rejectsInvalidTokenClaimsSignatureAlgorithmAndWindowWith401() {
        assertCode(token -> { throw new BadJwtException("bad"); }, 100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> validJwt("HS256", "42", ISSUER, AUDIENCE, 100L, 1001L, NOW.minusSeconds(10), NOW.plusSeconds(300)),
                100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> validJwt("RS256", "42", "https://wrong", AUDIENCE, 100L, 1001L, NOW.minusSeconds(10), NOW.plusSeconds(300)),
                100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> validJwt("RS256", "42", ISSUER, "wrong-aud", 100L, 1001L, NOW.minusSeconds(10), NOW.plusSeconds(300)),
                100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> validJwt("RS256", "42", ISSUER, AUDIENCE, 100L, 1001L, NOW.minusSeconds(60), NOW.minusSeconds(1)),
                100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> validJwt("RS256", "42", ISSUER, AUDIENCE, 100L, 1001L, NOW.plusSeconds(60), NOW.plusSeconds(300)),
                100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> validJwt("RS256", "42", ISSUER, AUDIENCE, null, 1001L, NOW.minusSeconds(10), NOW.plusSeconds(300)),
                100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> validJwt("RS256", "42", ISSUER, AUDIENCE, 100L, null, NOW.minusSeconds(10), NOW.plusSeconds(300)),
                100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> validJwt("RS256", "0", ISSUER, AUDIENCE, 100L, 1001L, NOW.minusSeconds(10), NOW.plusSeconds(300)),
                100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> validJwt("RS256", "42", ISSUER, AUDIENCE, 100L, 1001L, NOW.minusSeconds(10), NOW.plusSeconds(300)),
                0L, "TENANT_CONTEXT_REQUIRED");
    }

    @Test
    void rejectsFutureIatMalformedClaimTypesOverflowAndMismatchedAuthorityResult() {
        // Future iat -> 401.
        assertCode(token -> jwtWithClaims(Map.of(
                "sub", "42", "iss", ISSUER, "aud", List.of(AUDIENCE),
                "tenantId", 100L, "membershipId", 1001L,
                "iat", NOW.plusSeconds(5), "exp", NOW.plusSeconds(300))), 100L, "TENANT_CONTEXT_REQUIRED");

        // Non-Instant exp/nbf/iat, non-String aud, numeric sub, Long overflow claims -> 401.
        assertCode(token -> jwtWithClaims(Map.of(
                "sub", "42", "iss", ISSUER, "aud", List.of(AUDIENCE),
                "tenantId", 100L, "membershipId", 1001L, "exp", "not-an-instant")), 100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> jwtWithClaims(Map.of(
                "sub", "42", "iss", ISSUER, "aud", List.of(AUDIENCE),
                "tenantId", 100L, "membershipId", 1001L, "nbf", 12345L, "exp", NOW.plusSeconds(300))), 100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> jwtWithClaims(Map.of(
                "sub", "42", "iss", ISSUER, "aud", List.of(AUDIENCE),
                "tenantId", 100L, "membershipId", 1001L, "iat", "not-an-instant", "exp", NOW.plusSeconds(300))), 100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> jwtWithClaims(Map.of(
                "sub", "42", "iss", ISSUER, "aud", 12345,
                "tenantId", 100L, "membershipId", 1001L, "exp", NOW.plusSeconds(300))), 100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> jwtWithClaims(Map.of(
                "sub", 42L, "iss", ISSUER, "aud", List.of(AUDIENCE),
                "tenantId", 100L, "membershipId", 1001L, "exp", NOW.plusSeconds(300))), 100L, "TENANT_CONTEXT_REQUIRED");
        assertCode(token -> jwtWithClaims(Map.of(
                "sub", "9999999999999999999999999", "iss", ISSUER, "aud", List.of(AUDIENCE),
                "tenantId", 100L, "membershipId", 1001L, "exp", NOW.plusSeconds(300))), 100L, "TENANT_CONTEXT_REQUIRED");

        // Missing exp in both claims map and Jwt header -> 401.
        Map<String, Object> noExp = new HashMap<>();
        noExp.put("sub", "42");
        noExp.put("iss", ISSUER);
        noExp.put("aud", List.of(AUDIENCE));
        noExp.put("tenantId", 100L);
        noExp.put("membershipId", 1001L);
        assertCode(token -> new Jwt("signed-token", NOW.minusSeconds(10), null,
                Map.of("alg", "RS256", "typ", "JWT"), noExp), 100L, "TENANT_CONTEXT_REQUIRED");

        // Authority returning null or mismatched TenantContext -> 403 TENANT_ACCESS_DENIED.
        for (MembershipAuthority broken : List.<MembershipAuthority>of(
                (u, t, m) -> null,
                (u, t, m) -> new TenantContext(t, 9999L, u))) {
            JwtMembershipAuthenticator auth = new JwtMembershipAuthenticator(
                    token -> validJwt("RS256", "42", ISSUER, AUDIENCE, 100L, 1001L, NOW.minusSeconds(10), NOW.plusSeconds(300)),
                    broken, ISSUER, AUDIENCE, Clock.fixed(NOW, ZoneOffset.UTC));
            BusinessException ex = assertThrows(BusinessException.class, () -> auth.authenticate("signed-token", 100L));
            assertEquals(CommonErrors.TENANT_ACCESS_DENIED, ex.error());
        }
    }

    private static Jwt jwtWithClaims(Map<String, Object> claims) {
        return new Jwt("signed-token", NOW.minusSeconds(20), NOW.plusSeconds(300),
                Map.of("alg", "RS256", "typ", "JWT"), claims);
    }

    private static void assertCode(JwtDecoder decoder, long selectedTenantId, String expectedCode) {
        JwtMembershipAuthenticator authenticator = new JwtMembershipAuthenticator(
                decoder, (u, t, m) -> new TenantContext(t, m, u),
                ISSUER, AUDIENCE, Clock.fixed(NOW, ZoneOffset.UTC));
        BusinessException failure = assertThrows(BusinessException.class,
                () -> authenticator.authenticate("signed-token", selectedTenantId));
        assertEquals(expectedCode, failure.error().code());
    }

    private static Jwt validJwt(String alg, String sub, String iss, String aud,
            Object tenantId, Object membershipId, Instant nbf, Instant exp) {
        Map<String, Object> claims = new HashMap<>();
        if (sub != null) claims.put("sub", sub);
        if (iss != null) claims.put("iss", iss);
        if (aud != null) claims.put("aud", List.of(aud));
        if (tenantId != null) claims.put("tenantId", tenantId);
        if (membershipId != null) claims.put("membershipId", membershipId);
        claims.put("iat", NOW.minusSeconds(20));
        if (nbf != null) claims.put("nbf", nbf);
        claims.put("exp", exp);
        return new Jwt("signed-token", NOW.minusSeconds(20), exp, Map.of("alg", alg, "typ", "JWT"), claims);
    }
}
