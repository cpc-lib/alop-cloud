package com.company.alop.framework.test.support;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.common.messaging.InternalEventContextAutoConfiguration;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.iam.api.dto.PlatformAuthorizationError;
import com.company.alop.iam.api.dto.PlatformAuthorizationRequest;
import com.company.alop.iam.api.dto.PlatformAuthorizationResponse;
import com.company.alop.iam.application.service.JwtPlatformAuthorizer;
import com.company.alop.iam.infrastructure.config.IamPlatformAuthorizationConfiguration;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcPlatformAuthorizationAuthority;
import com.company.alop.iam.interfaces.internal.PlatformAuthorizationController;
import com.company.alop.tenant.application.service.CreateTenantService;
import com.company.alop.tenant.infrastructure.messaging.JdbcTenantProvisioningRequestedPublisher;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantCreateIdempotencyRepository;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantPackageRepository;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantRepository;
import com.company.alop.tenant.infrastructure.security.IamPlatformAuthorizationClient;
import com.company.alop.tenant.interfaces.rest.CreateTenantAcceptedResponse;
import com.company.alop.tenant.interfaces.rest.CreateTenantRequestV2;
import com.company.alop.tenant.interfaces.rest.TenantCreateError;
import com.company.alop.tenant.interfaces.rest.TenantCreateV2Controller;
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
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestClient;

/**
 * Real MySQL 8 + RS256 RSA JWT integration verification for IAM platform authorization
 * and live HTTP wiring from Tenant v2 controller through IamPlatformAuthorizationClient.
 */
class IntegrationIamPlatformAuthorizationIT {
    private static final String ISSUER = "https://iam.alop.internal";
    private static final String AUDIENCE = "alop-platform";
    private static final ObjectMapper JSON = new ObjectMapper();

    private static MysqlDataSource source;
    private static RSAPrivateKey signingKey;
    private static RSAPrivateKey untrustedKey;
    private static PlatformAuthorizationController iamController;
    private static HttpServer internalIamServer;
    private static AnnotationConfigApplicationContext tenantCtx;
    private static TenantCreateV2Controller tenantController;

    private static String initialCatalogCheckCount;
    private static String initialDefaultAssignmentsCount;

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

        // Verify V2 migration seeded catalog rows cleanly without any default user assignment.
        initialCatalogCheckCount = queryOne(
                "SELECT COUNT(*) FROM platform_role_permission rp "
                        + "JOIN platform_role r ON r.id=rp.role_id AND r.role_code='PLATFORM_TENANT_OPERATOR' AND r.status='ACTIVE' "
                        + "JOIN platform_permission p ON p.id=rp.permission_id AND p.permission_code='platform:tenant:create' AND p.status='ACTIVE'");
        initialDefaultAssignmentsCount = queryOne("SELECT COUNT(*) FROM platform_user_role");

        KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
        rsa.initialize(2048);
        KeyPair trustedPair = rsa.generateKeyPair();
        signingKey = (RSAPrivateKey) trustedPair.getPrivate();
        RSAPublicKey trustedPublicKey = (RSAPublicKey) trustedPair.getPublic();
        untrustedKey = (RSAPrivateKey) rsa.generateKeyPair().getPrivate();

        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(trustedPublicKey)
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        decoder.setClaimSetConverter(IamPlatformAuthorizationConfiguration.claimSetConverter());

        JdbcPlatformAuthorizationAuthority authority = new JdbcPlatformAuthorizationAuthority(source);
        JwtPlatformAuthorizer authorizer = new JwtPlatformAuthorizer(
                decoder, authority, ISSUER, AUDIENCE, Clock.systemUTC());
        iamController = new PlatformAuthorizationController(authorizer);

        internalIamServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        internalIamServer.createContext("/internal/iam/v1/platform/authorize", exchange -> {
            String authHeader = exchange.getRequestHeaders().getFirst("Authorization");
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            PlatformAuthorizationRequest req = reqBytes.length == 0
                    ? null : JSON.readValue(reqBytes, PlatformAuthorizationRequest.class);
            ResponseEntity<?> result = iamController.authorize(authHeader, req);
            byte[] respBytes = JSON.writeValueAsBytes(result.getBody());
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(result.getStatusCode().value(), respBytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(respBytes);
            }
        });
        internalIamServer.start();

        tenantCtx = new AnnotationConfigApplicationContext();
        tenantCtx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("tenant",
                Map.of("alop.messaging.internal.service-name", "alop-tenant")));
        tenantCtx.register(InternalEventContextAutoConfiguration.class);
        tenantCtx.refresh();
        InternalEventContext.Provider tenantProvider = tenantCtx.getBean(InternalEventContext.Provider.class);

        AtomicLong ids = new AtomicLong(90000L);
        CreateTenantService createService = new CreateTenantService(
                source,
                new JdbcTenantRepository(source),
                new JdbcTenantPackageRepository(source),
                new JdbcTenantCreateIdempotencyRepository(source),
                ids::incrementAndGet,
                ids::incrementAndGet,
                new JdbcTenantProvisioningRequestedPublisher(new JdbcOutboxStore(), ids::incrementAndGet, tenantProvider));
        RestClient iamRestClient = RestClient.builder()
                .baseUrl("http://127.0.0.1:" + internalIamServer.getAddress().getPort())
                .build();
        tenantController = new TenantCreateV2Controller(
                new IamPlatformAuthorizationClient(iamRestClient), createService);
    }

    @AfterAll
    static void close() {
        if (internalIamServer != null) {
            internalIamServer.stop(0);
        }
        if (tenantCtx != null) {
            tenantCtx.close();
        }
    }

    @BeforeEach
    void seed() throws Exception {
        for (String table : List.of("mq_outbox", "idempotency_record", "tenant", "tenant_package",
                "platform_user_role", "platform_role_permission", "platform_role", "platform_permission",
                "user_role", "role_permission", "role", "tenant_user_membership", "platform_user")) {
            exec("DELETE FROM " + table);
        }
        exec("INSERT INTO tenant_package (id, package_code, package_name, status, capability_json) "
                + "VALUES (1, 'standard', 'Standard', 'ACTIVE', '{}')");
        exec("INSERT INTO platform_user(id, username, password_hash, status) VALUES "
                + "(42, 'user42', 'hash', 'ACTIVE'),"
                + "(43, 'user43', 'hash', 'DISABLED'),"
                + "(44, 'user44', 'hash', 'ACTIVE')");
        exec("INSERT INTO platform_permission(id, permission_code, permission_name, module_code, status) VALUES "
                + "(8001, 'platform:tenant:create', 'Create tenant', 'platform', 'ACTIVE'),"
                + "(8002, 'platform:tenant:suspend', 'Suspend tenant', 'platform', 'ACTIVE')");
        exec("INSERT INTO platform_role(id, role_code, role_name, status, risk_level) VALUES "
                + "(8101, 'PLATFORM_OPERATOR', 'Platform operator', 'ACTIVE', 3),"
                + "(8102, 'PLATFORM_DISABLED', 'Disabled platform role', 'DISABLED', 3)");
        exec("INSERT INTO platform_role_permission(role_id, permission_id) VALUES "
                + "(8101, 8001), (8101, 8002), (8102, 8001)");
        exec("INSERT INTO platform_user_role(user_id, role_id, status) VALUES "
                + "(42, 8101, 'ACTIVE'), (43, 8101, 'ACTIVE')");
        // User 44 has only a tenant membership + tenant role, and zero platform_user_role assignments.
        exec("INSERT INTO tenant_user_membership(id, tenant_id, user_id, status, version) "
                + "VALUES (901, 100, 44, 'ACTIVE', 0)");
        exec("INSERT INTO role(id, tenant_id, role_code, role_name, status, risk_level) "
                + "VALUES (902, 100, 'TENANT_ADMIN', 'Tenant Admin', 'ACTIVE', 1)");
        exec("INSERT INTO user_role(tenant_id, membership_id, role_id) VALUES (100, 901, 902)");
    }

    @Test
    void v2MigrationSeedsPlatformCatalogWithZeroDefaultUserAssignments() {
        assertEquals("1", initialCatalogCheckCount);
        assertEquals("0", initialDefaultAssignmentsCount);
    }

    @Test
    void allowsActivePlatformOperatorAndDeniesImmediatelyAfterRevocation() throws Exception {
        String token = signJwt(signingKey, "42", ISSUER, AUDIENCE,
                Instant.now().minusSeconds(10), Instant.now().plusSeconds(300));

        ResponseEntity<?> allowed = iamController.authorize("Bearer " + token,
                new PlatformAuthorizationRequest("platform:tenant:create"));
        assertEquals(HttpStatus.OK, allowed.getStatusCode());
        assertEquals(new PlatformAuthorizationResponse(42L, "platform:tenant:create"), allowed.getBody());

        // Revocation takes effect immediately on the next request (no positive caching).
        exec("UPDATE platform_user_role SET status='DISABLED' WHERE user_id=42");
        ResponseEntity<?> revoked = iamController.authorize("Bearer " + token,
                new PlatformAuthorizationRequest("platform:tenant:create"));
        assertEquals(HttpStatus.FORBIDDEN, revoked.getStatusCode());
        assertEquals(new PlatformAuthorizationError("TENANT_ACCESS_DENIED"), revoked.getBody());

        // Re-enable user_role but assign only disabled role 8102 -> still denied.
        exec("DELETE FROM platform_user_role WHERE user_id=42");
        exec("INSERT INTO platform_user_role(user_id, role_id, status) VALUES (42, 8102, 'ACTIVE')");
        ResponseEntity<?> disabledRole = iamController.authorize("Bearer " + token,
                new PlatformAuthorizationRequest("platform:tenant:create"));
        assertEquals(HttpStatus.FORBIDDEN, disabledRole.getStatusCode());
        assertEquals(new PlatformAuthorizationError("TENANT_ACCESS_DENIED"), disabledRole.getBody());
    }

    @Test
    void deniesDisabledUserUnknownPermissionAndTenantMembershipOnlyUser() throws Exception {
        Instant nbf = Instant.now().minusSeconds(10);
        Instant exp = Instant.now().plusSeconds(300);

        ResponseEntity<?> disabledUser = iamController.authorize(
                "Bearer " + signJwt(signingKey, "43", ISSUER, AUDIENCE, nbf, exp),
                new PlatformAuthorizationRequest("platform:tenant:create"));
        assertEquals(HttpStatus.FORBIDDEN, disabledUser.getStatusCode());
        assertEquals(new PlatformAuthorizationError("TENANT_ACCESS_DENIED"), disabledUser.getBody());

        ResponseEntity<?> unknownPerm = iamController.authorize(
                "Bearer " + signJwt(signingKey, "42", ISSUER, AUDIENCE, nbf, exp),
                new PlatformAuthorizationRequest("platform:unknown:permission"));
        assertEquals(HttpStatus.FORBIDDEN, unknownPerm.getStatusCode());
        assertEquals(new PlatformAuthorizationError("TENANT_ACCESS_DENIED"), unknownPerm.getBody());

        ResponseEntity<?> tenantOnlyUser = iamController.authorize(
                "Bearer " + signJwt(signingKey, "44", ISSUER, AUDIENCE, nbf, exp),
                new PlatformAuthorizationRequest("platform:tenant:create"));
        assertEquals(HttpStatus.FORBIDDEN, tenantOnlyUser.getStatusCode());
        assertEquals(new PlatformAuthorizationError("TENANT_ACCESS_DENIED"), tenantOnlyUser.getBody());
    }

    @Test
    void rejectsWrongIssuerAudienceExpiryNotBeforeAndInvalidSignature() throws Exception {
        Instant validNbf = Instant.now().minusSeconds(10);
        Instant validExp = Instant.now().plusSeconds(300);

        assertUnauthorized(signJwt(signingKey, "42", "https://wrong.issuer", AUDIENCE, validNbf, validExp));
        assertUnauthorized(signJwt(signingKey, "42", ISSUER, "wrong-audience", validNbf, validExp));
        assertUnauthorized(signJwt(signingKey, "42", ISSUER, AUDIENCE,
                Instant.now().minusSeconds(120), Instant.now().minusSeconds(5)));
        assertUnauthorized(signJwt(signingKey, "42", ISSUER, AUDIENCE,
                Instant.now().plusSeconds(60), Instant.now().plusSeconds(300)));
        assertUnauthorized(signJwt(untrustedKey, "42", ISSUER, AUDIENCE, validNbf, validExp));
    }

    @Test
    void tenantControllerIntegratesLiveWithIamEndpointFor202AllowAnd403Deny() throws Exception {
        Instant nbf = Instant.now().minusSeconds(10);
        Instant exp = Instant.now().plusSeconds(300);
        String operatorJwt = signJwt(signingKey, "42", ISSUER, AUDIENCE, nbf, exp);
        String tenantOnlyJwt = signJwt(signingKey, "44", ISSUER, AUDIENCE, nbf, exp);
        String untrustedJwt = signJwt(untrustedKey, "42", ISSUER, AUDIENCE, nbf, exp);

        // Tenant-only user denied before any tenant or outbox write.
        ResponseEntity<?> denied = tenantController.create("idem-live-deny-1", "Bearer " + tenantOnlyJwt,
                new CreateTenantRequestV2("acme-deny", "Acme Deny", "ENTERPRISE", "standard",
                        44L, "req-live-deny-1", "Asia/Shanghai", "CNY"));
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode());
        assertEquals("TENANT_ACCESS_DENIED", assertInstanceOf(TenantCreateError.class, denied.getBody()).code());
        assertEquals("0", queryOne("SELECT COUNT(*) FROM tenant"));
        assertEquals("0", queryOne("SELECT COUNT(*) FROM mq_outbox"));

        // Invalid signature JWT denied before any tenant or outbox write.
        ResponseEntity<?> invalidSig = tenantController.create("idem-live-deny-2", "Bearer " + untrustedJwt,
                new CreateTenantRequestV2("acme-sig", "Acme Sig", "ENTERPRISE", "standard",
                        44L, "req-live-deny-2", "Asia/Shanghai", "CNY"));
        assertEquals(HttpStatus.FORBIDDEN, invalidSig.getStatusCode());
        assertEquals("TENANT_ACCESS_DENIED", assertInstanceOf(TenantCreateError.class, invalidSig.getBody()).code());
        assertEquals("0", queryOne("SELECT COUNT(*) FROM tenant"));

        // Authorized platform operator 42 creates tenant targeting adminUserId=44 -> 202 Accepted.
        ResponseEntity<?> accepted = tenantController.create("idem-live-ok-1", "Bearer " + operatorJwt,
                new CreateTenantRequestV2("acme-live-ok", "Acme Live", "ENTERPRISE", "standard",
                        44L, "req-live-ok-1", "Asia/Tokyo", "USD"));
        assertEquals(HttpStatus.ACCEPTED, accepted.getStatusCode());
        CreateTenantAcceptedResponse body = assertInstanceOf(CreateTenantAcceptedResponse.class, accepted.getBody());
        assertEquals("CREATING", body.status());
        assertEquals("1", queryOne("SELECT COUNT(*) FROM tenant WHERE id=" + body.tenantId()));
        assertEquals("1", queryOne("SELECT COUNT(*) FROM mq_outbox WHERE event_type='tenant.provisioning.requested.v1'"));
        assertEquals("44", JSON.readTree(queryOne("SELECT payload FROM mq_outbox")).path("data").path("adminUserId").asText());
    }

    private static void assertUnauthorized(String jwt) {
        ResponseEntity<?> response = iamController.authorize("Bearer " + jwt,
                new PlatformAuthorizationRequest("platform:tenant:create"));
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals(new PlatformAuthorizationError("TENANT_CONTEXT_REQUIRED"), response.getBody());
    }

    private static String signJwt(RSAPrivateKey key, String subject, String issuer, String audience,
            Instant notBefore, Instant expiresAt) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(subject)
                .issuer(issuer)
                .audience(audience)
                .issueTime(Date.from(notBefore))
                .notBeforeTime(Date.from(notBefore))
                .expirationTime(Date.from(expiresAt))
                .build();
        SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        signed.sign(new RSASSASigner(key));
        return signed.serialize();
    }

    private static void exec(String sql) throws SQLException {
        try (Connection db = source.getConnection(); var st = db.createStatement()) {
            st.execute(sql);
        }
    }

    private static String queryOne(String sql) throws SQLException {
        try (Connection db = source.getConnection();
             var st = db.createStatement();
             var rows = st.executeQuery(sql)) {
            assertTrue(rows.next(), "Expected row for: " + sql);
            return rows.getString(1);
        }
    }
}
