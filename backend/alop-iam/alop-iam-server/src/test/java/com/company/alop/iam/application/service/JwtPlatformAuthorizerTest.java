package com.company.alop.iam.application.service;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.iam.infrastructure.config.IamPlatformAuthorizationConfiguration;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

class JwtPlatformAuthorizerTest {
    private static final Instant NOW = Instant.parse("2026-10-26T12:00:00Z");
    private static final String ISSUER = "https://issuer.example.test/iam";
    private static final String AUDIENCE = "alop-admin";

    @Test
    void acceptsActivePlatformTokenWithoutTenantClaims() throws Exception {
        JwtPlatformAuthorizer authorizer = new JwtPlatformAuthorizer(
                jwtDecoderFor("42", ISSUER, AUDIENCE),
                (userId, permission) -> {
                    assertEquals(42L, userId);
                    assertEquals("platform:tenant:create", permission);
                },
                ISSUER, AUDIENCE, fixedClock());

        assertEquals(new PlatformAuthorizationDecision(42L, "platform:tenant:create"),
                authorizer.authorize("signed-token", "platform:tenant:create"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void rejectsBlankTokenOrPermissionBeforeDecoding(String blank) {
        AtomicInteger decodeCalls = new AtomicInteger();
        JwtDecoder decoder = token -> {
            decodeCalls.incrementAndGet();
            return buildJwt("RS256", "42", ISSUER, AUDIENCE, NOW.minusSeconds(10), NOW.plusSeconds(300));
        };
        JwtPlatformAuthorizer authorizer = new JwtPlatformAuthorizer(
                decoder, (u, p) -> { }, ISSUER, AUDIENCE, fixedClock());

        assertErrorCode(authorizer, blank, "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");
        assertErrorCode(authorizer, "signed-token", blank, "TENANT_CONTEXT_REQUIRED");
        assertEquals(0, decodeCalls.get());
    }

    @Test
    void rejectsDecoderJwtException() {
        JwtPlatformAuthorizer authorizer = new JwtPlatformAuthorizer(
                token -> { throw new BadJwtException("bad signature"); },
                (u, p) -> { }, ISSUER, AUDIENCE, fixedClock());

        assertErrorCode(authorizer, "tampered-token", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");
    }

    @Test
    void rejectsMissingIssuerOrAudienceOnTenantFreeToken() {
        JwtPlatformAuthorizer authorizer = authorizerForJwt("42", null, null);
        assertErrorCode(authorizer, "signed-token", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");
    }

    @Test
    void rejectsWrongIssuer() {
        assertErrorCode(authorizerForJwt("42", "https://wrong.example", AUDIENCE),
                "signed-token", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");
    }

    @Test
    void rejectsWrongAudience() {
        assertErrorCode(authorizerForJwt("42", ISSUER, "other-api"),
                "signed-token", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");
    }

    @Test
    void rejectsExpiredAndNotYetValidTokens() {
        assertErrorCode(expiredAuthorizer(),
                "signed-token", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");

        JwtDecoder futureNbf = token -> buildJwt("RS256", "42", ISSUER, AUDIENCE,
                NOW.plusSeconds(30), NOW.plusSeconds(300));
        JwtPlatformAuthorizer notYetValid = new JwtPlatformAuthorizer(
                futureNbf, (u, p) -> { }, ISSUER, AUDIENCE, fixedClock());
        assertErrorCode(notYetValid, "signed-token", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");
    }

    @Test
    void rejectsNonRs256Token() {
        assertErrorCode(nonRs256Authorizer(),
                "signed-token", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-5", "abc", "0042", " 42"})
    void rejectsInvalidSubjectClaim(String subject) {
        assertErrorCode(authorizerForJwt(subject, ISSUER, AUDIENCE),
                "signed-token", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");
    }

    @Test
    void rejectsPermissionDenied() {
        JwtPlatformAuthorizer authorizer = authorizerWithDeniedAuthority();
        assertErrorCode(authorizer, "signed-token", "platform:tenant:create", "TENANT_ACCESS_DENIED");
    }

    @Test
    void acceptsRealRs256JwtWithoutIatClaimWhenDecodedByConfiguredNimbusDecoder() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("42")
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .notBeforeTime(Date.from(now.minusSeconds(10)))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .build();
        SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        signed.sign(new RSASSASigner((RSAPrivateKey) pair.getPrivate()));

        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) pair.getPublic())
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        decoder.setClaimSetConverter(IamPlatformAuthorizationConfiguration.claimSetConverter());

        JwtPlatformAuthorizer authorizer = new JwtPlatformAuthorizer(
                decoder, (userId, permission) -> assertEquals(42L, userId),
                ISSUER, AUDIENCE, Clock.systemUTC());

        assertEquals(new PlatformAuthorizationDecision(42L, "platform:tenant:create"),
                authorizer.authorize(signed.serialize(), "platform:tenant:create"));
    }

    @Test
    void rejectsMalformedOrCoercedRawClaimsAs401InsteadOfThrowingIllegalArgumentException() {
        // Null aud value in claims map (would trigger Assert.notNull in ClaimAccessor.getAudience).
        Map<String, Object> nullAud = validRawClaims();
        nullAud.put("aud", null);
        assertErrorCode(authorizerWithRawClaims(nullAud), "t", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");

        // Non-string element in aud collection (must not be accepted via Object.toString coercion).
        Map<String, Object> nonStringAud = validRawClaims();
        nonStringAud.put("aud", List.of(new Object() {
            @Override
            public String toString() {
                return AUDIENCE;
            }
        }));
        assertErrorCode(authorizerWithRawClaims(nonStringAud), "t", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");

        // Non-string sub claim (numeric 42 instead of string "42").
        Map<String, Object> numericSub = validRawClaims();
        numericSub.put("sub", 42L);
        assertErrorCode(authorizerWithRawClaims(numericSub), "t", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");

        // Null or non-Instant nbf claim in claims map.
        Map<String, Object> badNbf = validRawClaims();
        badNbf.put("nbf", "not-an-instant");
        assertErrorCode(authorizerWithRawClaims(badNbf), "t", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");

        Map<String, Object> nullNbf = validRawClaims();
        nullNbf.put("nbf", null);
        assertErrorCode(authorizerWithRawClaims(nullNbf), "t", "platform:tenant:create", "TENANT_CONTEXT_REQUIRED");
    }

    private static Map<String, Object> validRawClaims() {
        Map<String, Object> claims = new HashMap<>();
        claims.put("sub", "42");
        claims.put("iss", ISSUER);
        claims.put("aud", List.of(AUDIENCE));
        claims.put("iat", NOW.minusSeconds(20));
        claims.put("nbf", NOW.minusSeconds(10));
        claims.put("exp", NOW.plusSeconds(300));
        return claims;
    }

    private static JwtPlatformAuthorizer authorizerWithRawClaims(Map<String, Object> rawClaims) {
        Jwt jwt = new Jwt("signed-token", NOW.minusSeconds(20), NOW.plusSeconds(300),
                Map.of("alg", "RS256", "typ", "JWT"), rawClaims);
        return new JwtPlatformAuthorizer(token -> jwt, (u, p) -> { }, ISSUER, AUDIENCE, fixedClock());
    }

    private static Clock fixedClock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }

    private static JwtDecoder jwtDecoderFor(String subject, String issuer, String audience) {
        return token -> buildJwt("RS256", subject, issuer, audience, NOW.minusSeconds(10), NOW.plusSeconds(300));
    }

    private static JwtPlatformAuthorizer authorizerForJwt(String subject, String issuer, String audience) {
        return new JwtPlatformAuthorizer(jwtDecoderFor(subject, issuer, audience),
                (u, p) -> { }, ISSUER, AUDIENCE, fixedClock());
    }

    private static JwtPlatformAuthorizer expiredAuthorizer() {
        JwtDecoder expired = token -> buildJwt("RS256", "42", ISSUER, AUDIENCE,
                NOW.minusSeconds(600), NOW.minusSeconds(1));
        return new JwtPlatformAuthorizer(expired, (u, p) -> { }, ISSUER, AUDIENCE, fixedClock());
    }

    private static JwtPlatformAuthorizer nonRs256Authorizer() {
        JwtDecoder hs256 = token -> buildJwt("HS256", "42", ISSUER, AUDIENCE,
                NOW.minusSeconds(10), NOW.plusSeconds(300));
        return new JwtPlatformAuthorizer(hs256, (u, p) -> { }, ISSUER, AUDIENCE, fixedClock());
    }

    private static JwtPlatformAuthorizer authorizerWithDeniedAuthority() {
        return new JwtPlatformAuthorizer(
                jwtDecoderFor("42", ISSUER, AUDIENCE),
                (u, p) -> { throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED); },
                ISSUER, AUDIENCE, fixedClock());
    }

    private static Jwt buildJwt(String alg, String subject, String issuer, String audience,
            Instant notBefore, Instant expiresAt) {
        Map<String, Object> headers = Map.of("alg", alg, "typ", "JWT");
        Map<String, Object> claims = new HashMap<>();
        if (subject != null) {
            claims.put("sub", subject);
        }
        if (issuer != null) {
            claims.put("iss", issuer);
        }
        if (audience != null) {
            claims.put("aud", List.of(audience));
        }
        claims.put("iat", NOW.minusSeconds(20));
        if (notBefore != null) {
            claims.put("nbf", notBefore);
        }
        return new Jwt("signed-token", NOW.minusSeconds(20), expiresAt, headers, claims);
    }

    private static void assertErrorCode(JwtPlatformAuthorizer authorizer, String token,
            String permission, String expectedCode) {
        BusinessException failure = assertThrows(BusinessException.class,
                () -> authorizer.authorize(token, permission));
        assertEquals(expectedCode, failure.error().code());
    }
}
