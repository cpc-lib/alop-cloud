package com.company.alop.framework.test.support;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.iam.application.service.JwtMembershipAuthenticator;
import com.company.alop.iam.application.service.MembershipVerificationService;
import com.company.alop.iam.infrastructure.config.IamJwtConfiguration;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcMembershipAuthority;
import com.company.alop.iam.interfaces.internal.MembershipVerificationController;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mysql.cj.jdbc.MysqlDataSource;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Real MySQL 8 + RS256 RSA JWT integration verification for IAM live membership verification
 * over POST /internal/iam/v1/membership/verify.
 */
class IntegrationIamMembershipIT {
    private static final String ISSUER = "https://iam.alop.internal";
    private static final String AUDIENCE = "alop-api";
    private static final ObjectMapper JSON = new ObjectMapper();

    private static MysqlDataSource source;
    private static RSAPrivateKey signingKey;
    private static RSAPrivateKey untrustedKey;
    private static NimbusJwtDecoder decoder;
    private static HttpServer internalIamServer;
    private static HttpClient httpClient;
    private static URI verifyUri;

    @BeforeAll
    static void init() throws Exception {
        String url = System.getProperty("alop.mysql.jdbcUrl");
        String password = System.getProperty("alop.mysql.password");
        if (url == null || !url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/alop_schema_it(?:\\?.*)?")
                || password == null) {
            throw new IllegalStateException("Requires disposable loopback alop_schema_it MySQL");
        }
        source = new MysqlDataSource();
        source.setURL(url);
        source.setUser("root");
        source.setPassword(password);

        KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
        rsa.initialize(2048);
        KeyPair trustedPair = rsa.generateKeyPair();
        signingKey = (RSAPrivateKey) trustedPair.getPrivate();
        RSAPublicKey trustedPublicKey = (RSAPublicKey) trustedPair.getPublic();
        untrustedKey = (RSAPrivateKey) rsa.generateKeyPair().getPrivate();

        decoder = NimbusJwtDecoder.withPublicKey(trustedPublicKey)
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        decoder.setClaimSetConverter(IamJwtConfiguration.claimSetConverter());

        JdbcMembershipAuthority authority = new JdbcMembershipAuthority(source);
        JwtMembershipAuthenticator authenticator = new JwtMembershipAuthenticator(
                decoder, authority, ISSUER, AUDIENCE, Clock.systemUTC());
        MembershipVerificationController controller = new MembershipVerificationController(
                new MembershipVerificationService(authenticator));

        internalIamServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        internalIamServer.createContext("/internal/iam/v1/membership/verify", exchange -> {
            if (!"POST".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                exchange.close();
                return;
            }
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            String selectedTenant = exchange.getRequestHeaders().getFirst("X-Selected-Tenant-Id");
            ResponseEntity<?> result = controller.verify(auth, selectedTenant);
            byte[] respBytes = JSON.writeValueAsBytes(result.getBody());
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(result.getStatusCode().value(), respBytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(respBytes);
            }
        });
        internalIamServer.start();
        httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        verifyUri = URI.create("http://127.0.0.1:" + internalIamServer.getAddress().getPort()
                + "/internal/iam/v1/membership/verify");
    }

    @AfterAll
    static void close() {
        if (internalIamServer != null) {
            internalIamServer.stop(0);
        }
    }

    @BeforeEach
    void seed() throws Exception {
        for (String table : List.of("user_role", "role_permission", "role",
                "tenant_user_membership", "platform_user_role", "platform_user")) {
            exec("DELETE FROM " + table);
        }
        exec("INSERT INTO platform_user(id, username, password_hash, status) VALUES "
                + "(42, 'tenantAUser', 'hash', 'ACTIVE'),"
                + "(43, 'tenantBUser', 'hash', 'ACTIVE'),"
                + "(44, 'disabledUser', 'hash', 'DISABLED')");
        exec("INSERT INTO tenant_user_membership(id, tenant_id, user_id, status, version) VALUES "
                + "(1001, 100, 42, 'ACTIVE', 0),"
                + "(2001, 200, 43, 'ACTIVE', 0),"
                + "(3001, 100, 44, 'ACTIVE', 0)");
    }

    @Test
    void admitsActiveMembershipAndReflectsImmediateDbRevocationWithoutCache() throws Exception {
        String token = signJwt(signingKey, "42", 100L, 1001L, ISSUER, AUDIENCE,
                Instant.now().minusSeconds(10), Instant.now().plusSeconds(300), true);

        HttpResponse<String> ok = postVerify("Bearer " + token, "100");
        assertEquals(200, ok.statusCode());
        JsonNode okJson = JSON.readTree(ok.body());
        assertEquals(3, okJson.size());
        assertEquals(42L, okJson.get("userId").asLong());
        assertEquals(100L, okJson.get("tenantId").asLong());
        assertEquals(1001L, okJson.get("membershipId").asLong());

        // Token omitting optional RFC 7519 iat claim must still be accepted cleanly.
        String tokenWithoutIat = signJwt(signingKey, "42", 100L, 1001L, ISSUER, AUDIENCE,
                Instant.now().minusSeconds(10), Instant.now().plusSeconds(300), false);
        HttpResponse<String> okNoIat = postVerify("Bearer " + tokenWithoutIat, "100");
        assertEquals(200, okNoIat.statusCode());

        // Disabling membership takes effect immediately on the next request.
        exec("UPDATE tenant_user_membership SET status='DISABLED' WHERE id=1001");
        HttpResponse<String> disabledMembership = postVerify("Bearer " + token, "100");
        assertEquals(403, disabledMembership.statusCode());
        assertEquals("TENANT_ACCESS_DENIED", JSON.readTree(disabledMembership.body()).get("code").asText());
        assertFalse(disabledMembership.body().contains(token));

        // Re-enable membership but disable user -> still rejected immediately.
        exec("UPDATE tenant_user_membership SET status='ACTIVE' WHERE id=1001");
        exec("UPDATE platform_user SET status='DISABLED' WHERE id=42");
        HttpResponse<String> disabledUser = postVerify("Bearer " + token, "100");
        assertEquals(403, disabledUser.statusCode());
        assertEquals("TENANT_ACCESS_DENIED", JSON.readTree(disabledUser.body()).get("code").asText());
    }

    @Test
    void enforcesTenantIsolationAndClaimAlignmentAgainstLiveMySqlState() throws Exception {
        Instant nbf = Instant.now().minusSeconds(10);
        Instant exp = Instant.now().plusSeconds(300);

        // Tenant A token selecting Tenant B -> 403.
        String tenantAToken = signJwt(signingKey, "42", 100L, 1001L, ISSUER, AUDIENCE, nbf, exp, true);
        HttpResponse<String> wrongSelector = postVerify("Bearer " + tenantAToken, "200");
        assertEquals(403, wrongSelector.statusCode());
        assertEquals("TENANT_ACCESS_DENIED", JSON.readTree(wrongSelector.body()).get("code").asText());

        // User 42 claiming Tenant B's membership 2001 (belongs to user 43) -> 403.
        String crossUserToken = signJwt(signingKey, "42", 200L, 2001L, ISSUER, AUDIENCE, nbf, exp, true);
        HttpResponse<String> crossUser = postVerify("Bearer " + crossUserToken, "200");
        assertEquals(403, crossUser.statusCode());
        assertEquals("TENANT_ACCESS_DENIED", JSON.readTree(crossUser.body()).get("code").asText());

        // User 42 claiming mismatched membershipId 9999 -> 403.
        String staleMembershipToken = signJwt(signingKey, "42", 100L, 9999L, ISSUER, AUDIENCE, nbf, exp, true);
        HttpResponse<String> staleMembership = postVerify("Bearer " + staleMembershipToken, "100");
        assertEquals(403, staleMembership.statusCode());
        assertEquals("TENANT_ACCESS_DENIED", JSON.readTree(staleMembership.body()).get("code").asText());

        // Disabled user 44 with ACTIVE membership 3001 -> 403.
        String disabledUserToken = signJwt(signingKey, "44", 100L, 3001L, ISSUER, AUDIENCE, nbf, exp, true);
        HttpResponse<String> disabledUser = postVerify("Bearer " + disabledUserToken, "100");
        assertEquals(403, disabledUser.statusCode());
        assertEquals("TENANT_ACCESS_DENIED", JSON.readTree(disabledUser.body()).get("code").asText());
    }

    @Test
    void rejectsUntrustedSignatureWrongIssuerAudienceTimingAndMissingClaimsWith401WithoutEchoingToken() throws Exception {
        Instant validNbf = Instant.now().minusSeconds(10);
        Instant validExp = Instant.now().plusSeconds(300);

        assertUnauthorized(signJwt(untrustedKey, "42", 100L, 1001L, ISSUER, AUDIENCE, validNbf, validExp, true));
        assertUnauthorized(signJwt(signingKey, "42", 100L, 1001L, "https://wrong.issuer", AUDIENCE, validNbf, validExp, true));
        assertUnauthorized(signJwt(signingKey, "42", 100L, 1001L, ISSUER, "wrong-audience", validNbf, validExp, true));
        assertUnauthorized(signJwt(signingKey, "42", 100L, 1001L, ISSUER, AUDIENCE,
                Instant.now().minusSeconds(120), Instant.now().minusSeconds(5), true));
        assertUnauthorized(signJwt(signingKey, "42", 100L, 1001L, ISSUER, AUDIENCE,
                Instant.now().plusSeconds(60), Instant.now().plusSeconds(300), true));
        assertUnauthorized(signJwt(signingKey, "42", 100L, null, ISSUER, AUDIENCE, validNbf, validExp, true));

        HttpResponse<String> missingAuth = postVerify(null, "100");
        assertEquals(401, missingAuth.statusCode());
        assertEquals("TENANT_CONTEXT_REQUIRED", JSON.readTree(missingAuth.body()).get("code").asText());

        HttpResponse<String> badTenant = postVerify("Bearer " + signJwt(signingKey, "42", 100L, 1001L,
                ISSUER, AUDIENCE, validNbf, validExp, true), "0");
        assertEquals(401, badTenant.statusCode());
        assertEquals("TENANT_CONTEXT_REQUIRED", JSON.readTree(badTenant.body()).get("code").asText());
    }

    @Test
    void failsClosedWith503WhenIamDatabaseIsUnavailable() throws Exception {
        JwtMembershipAuthenticator failingAuth = new JwtMembershipAuthenticator(
                decoder,
                (userId, tenantId, membershipId) -> {
                    throw new SQLException("simulated mysql outage");
                },
                ISSUER, AUDIENCE, Clock.systemUTC());
        MembershipVerificationController failingController = new MembershipVerificationController(
                new MembershipVerificationService(failingAuth));
        String token = signJwt(signingKey, "42", 100L, 1001L, ISSUER, AUDIENCE,
                Instant.now().minusSeconds(10), Instant.now().plusSeconds(300), true);

        ResponseEntity<?> response = failingController.verify("Bearer " + token, "100");
        assertEquals(503, response.getStatusCode().value());
        String serialized = JSON.writeValueAsString(response.getBody());
        assertEquals("IAM_UNAVAILABLE", JSON.readTree(serialized).get("code").asText());
        assertFalse(serialized.contains(token));
        assertFalse(serialized.contains("mysql"));
    }

    private static void assertUnauthorized(String token) throws Exception {
        HttpResponse<String> response = postVerify("Bearer " + token, "100");
        assertEquals(401, response.statusCode());
        assertEquals("TENANT_CONTEXT_REQUIRED", JSON.readTree(response.body()).get("code").asText());
        assertFalse(response.body().contains(token));
    }

    private static HttpResponse<String> postVerify(String authorization, String selectedTenant) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(verifyUri)
                .POST(HttpRequest.BodyPublishers.noBody())
                .timeout(Duration.ofSeconds(3));
        if (authorization != null) {
            req.header("Authorization", authorization);
        }
        if (selectedTenant != null) {
            req.header("X-Selected-Tenant-Id", selectedTenant);
        }
        return httpClient.send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String signJwt(RSAPrivateKey key, String subject, Long tenantId, Long membershipId,
            String issuer, String audience, Instant notBefore, Instant expiresAt, boolean includeIat) throws Exception {
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
                .subject(subject)
                .issuer(issuer)
                .audience(audience)
                .notBeforeTime(Date.from(notBefore))
                .expirationTime(Date.from(expiresAt));
        if (includeIat) {
            builder.issueTime(Date.from(notBefore));
        }
        if (tenantId != null) {
            builder.claim("tenantId", tenantId);
        }
        if (membershipId != null) {
            builder.claim("membershipId", membershipId);
        }
        SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), builder.build());
        signed.sign(new RSASSASigner(key));
        return signed.serialize();
    }

    private static void exec(String sql) throws SQLException {
        try (Connection db = source.getConnection(); var st = db.createStatement()) {
            st.execute(sql);
        }
    }
}
