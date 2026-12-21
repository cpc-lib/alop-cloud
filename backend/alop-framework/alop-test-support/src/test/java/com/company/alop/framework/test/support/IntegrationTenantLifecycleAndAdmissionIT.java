package com.company.alop.framework.test.support;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.common.messaging.InternalEventContextAutoConfiguration;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.iam.api.dto.PlatformAuthorizationRequest;
import com.company.alop.iam.application.service.JwtPlatformAuthorizer;
import com.company.alop.iam.infrastructure.config.IamJwtConfiguration;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcPlatformAuthorizationAuthority;
import com.company.alop.iam.interfaces.internal.PlatformAuthorizationController;
import com.company.alop.tenant.application.port.TenantLifecycleRepository;
import com.company.alop.tenant.application.service.TenantLifecycleService;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import com.company.alop.tenant.infrastructure.messaging.JdbcTenantLifecycleEventPublisher;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantAdmissionRepository;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantLifecycleRepository;
import com.company.alop.tenant.infrastructure.security.FailClosedTenantTerminationReadinessChecker;
import com.company.alop.tenant.infrastructure.security.IamPlatformAuthorizationClient;
import com.company.alop.tenant.interfaces.internal.TenantAdmissionController;
import com.company.alop.tenant.interfaces.rest.ReasonRequest;
import com.company.alop.tenant.interfaces.rest.TenantLifecycleApiResponse;
import com.company.alop.tenant.interfaces.rest.TenantLifecycleV1Controller;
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
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestClient;

/**
 * Real MySQL 8.4 + RS256 RSA JWT integration verification for zero-FOR-UPDATE optimistic-CAS
 * Tenant lifecycle commands, IAM V3 platform:tenant:suspend authorization, live Tenant admission
 * endpoint, Tenant A/B isolation, and concurrent optimistic-CAS conflict safety.
 */
class IntegrationTenantLifecycleAndAdmissionIT {
    private static final String ISSUER = "https://iam.alop.internal";
    private static final String AUDIENCE = "alop-platform";
    private static final ObjectMapper JSON = new ObjectMapper();

    private static MysqlDataSource source;
    private static RSAPrivateKey signingKey;
    private static HttpServer internalIamServer;
    private static ExecutorService iamServerPool;
    private static HttpServer internalTenantAdmissionServer;
    private static HttpClient httpClient;
    private static URI admissionUri;
    private static AnnotationConfigApplicationContext tenantCtx;
    private static InternalEventContext.Provider eventContextProvider;
    private static RestClient iamRestClient;
    private static TenantLifecycleService lifecycleService;
    private static TenantLifecycleV1Controller lifecycleController;

    private static String initialSuspendCatalogCount;
    private static String initialUserRoleCount;

    @BeforeAll
    static void init() throws Exception {
        String url = System.getProperty("alop.mysql.jdbcUrl");
        String iamUrl = System.getProperty("alop.mysql.iamJdbcUrl");
        String password = System.getProperty("alop.mysql.password");
        if (url == null || !url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/alop_schema_it(?:\\?.*)?")
                || iamUrl == null || !iamUrl.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/alop_iam_it(?:\\?.*)?")
                || password == null) {
            throw new IllegalStateException("Requires disposable loopback alop_schema_it and alop_iam_it MySQL");
        }
        source = new MysqlDataSource();
        source.setURL(url);
        source.setUser("root");
        source.setPassword(password);

        // Verify IAM V3 seeded platform:tenant:suspend bound to PLATFORM_TENANT_OPERATOR with zero default users
        // against the untouched alop_iam_it schema (independent of test-class execution order on alop_schema_it).
        MysqlDataSource iamSource = new MysqlDataSource();
        iamSource.setURL(iamUrl);
        iamSource.setUser("root");
        iamSource.setPassword(password);
        initialSuspendCatalogCount = queryOne(iamSource,
                "SELECT COUNT(*) FROM platform_role_permission rp "
                        + "JOIN platform_role r ON r.id=rp.role_id AND r.role_code='PLATFORM_TENANT_OPERATOR' AND r.status='ACTIVE' "
                        + "JOIN platform_permission p ON p.id=rp.permission_id AND p.permission_code='platform:tenant:suspend' AND p.status='ACTIVE'");
        initialUserRoleCount = queryOne(iamSource, "SELECT COUNT(*) FROM platform_user_role");

        KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
        rsa.initialize(2048);
        KeyPair trustedPair = rsa.generateKeyPair();
        signingKey = (RSAPrivateKey) trustedPair.getPrivate();
        RSAPublicKey trustedPublicKey = (RSAPublicKey) trustedPair.getPublic();

        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(trustedPublicKey)
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        decoder.setClaimSetConverter(IamJwtConfiguration.claimSetConverter());

        PlatformAuthorizationController iamController = new PlatformAuthorizationController(
                new JwtPlatformAuthorizer(decoder, new JdbcPlatformAuthorizationAuthority(source),
                        ISSUER, AUDIENCE, Clock.systemUTC()));

        iamServerPool = Executors.newFixedThreadPool(4);
        internalIamServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        internalIamServer.setExecutor(iamServerPool);
        internalIamServer.createContext("/internal/iam/v1/platform/authorize", exchange -> {
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            PlatformAuthorizationRequest req = reqBytes.length == 0
                    ? null : JSON.readValue(reqBytes, PlatformAuthorizationRequest.class);
            ResponseEntity<?> result = iamController.authorize(auth, req);
            byte[] respBytes = JSON.writeValueAsBytes(result.getBody());
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(result.getStatusCode().value(), respBytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(respBytes);
            }
        });
        internalIamServer.start();

        TenantAdmissionController admissionController = new TenantAdmissionController(
                new JdbcTenantAdmissionRepository(source));
        internalTenantAdmissionServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        internalTenantAdmissionServer.createContext("/internal/tenant/v1/admission/verify", exchange -> {
            HttpHeaders headers = new HttpHeaders();
            exchange.getRequestHeaders().forEach(headers::put);
            ResponseEntity<?> result = admissionController.verify(headers);
            byte[] respBytes = JSON.writeValueAsBytes(result.getBody());
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(result.getStatusCode().value(), respBytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(respBytes);
            }
        });
        internalTenantAdmissionServer.start();
        httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        admissionUri = URI.create("http://127.0.0.1:" + internalTenantAdmissionServer.getAddress().getPort()
                + "/internal/tenant/v1/admission/verify");

        tenantCtx = new AnnotationConfigApplicationContext();
        tenantCtx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("tenant",
                Map.of("alop.messaging.internal.service-name", "alop-tenant")));
        tenantCtx.register(InternalEventContextAutoConfiguration.class);
        tenantCtx.refresh();
        eventContextProvider = tenantCtx.getBean(InternalEventContext.Provider.class);

        AtomicLong eventIds = new AtomicLong(70000L);
        lifecycleService = new TenantLifecycleService(
                source,
                new JdbcTenantLifecycleRepository(source),
                new JdbcTenantLifecycleEventPublisher(new JdbcOutboxStore(), eventIds::incrementAndGet, eventContextProvider),
                new FailClosedTenantTerminationReadinessChecker());
        iamRestClient = RestClient.builder()
                .baseUrl("http://127.0.0.1:" + internalIamServer.getAddress().getPort())
                .build();
        lifecycleController = new TenantLifecycleV1Controller(
                new IamPlatformAuthorizationClient(iamRestClient), lifecycleService);
    }

    @AfterAll
    static void close() {
        if (internalIamServer != null) {
            internalIamServer.stop(0);
        }
        if (iamServerPool != null) {
            iamServerPool.shutdownNow();
        }
        if (internalTenantAdmissionServer != null) {
            internalTenantAdmissionServer.stop(0);
        }
        if (tenantCtx != null) {
            tenantCtx.close();
        }
    }

    @BeforeEach
    void seed() throws Exception {
        for (String table : List.of("mq_outbox", "tenant",
                "platform_user_role", "platform_role_permission", "platform_role", "platform_permission",
                "user_role", "role_permission", "role", "tenant_user_membership", "platform_user")) {
            exec("DELETE FROM " + table);
        }
        exec("INSERT INTO platform_user(id, username, password_hash, status) VALUES "
                + "(42, 'platOp', 'hash', 'ACTIVE'),"
                + "(44, 'tenantOnly', 'hash', 'ACTIVE')");
        exec("INSERT INTO platform_permission(id, permission_code, permission_name, module_code, status) VALUES "
                + "(700000000002, 'platform:tenant:suspend', 'Suspend/resume/terminate tenant', 'platform', 'ACTIVE')");
        exec("INSERT INTO platform_role(id, role_code, role_name, status, risk_level) VALUES "
                + "(700000000001, 'PLATFORM_TENANT_OPERATOR', 'Platform operator', 'ACTIVE', 3)");
        exec("INSERT INTO platform_role_permission(role_id, permission_id) VALUES (700000000001, 700000000002)");
        exec("INSERT INTO platform_user_role(user_id, role_id, status) VALUES (42, 700000000001, 'ACTIVE')");
        exec("INSERT INTO tenant(id, tenant_create_request_id, tenant_code, tenant_name, tenant_type, status, version) VALUES "
                + "(100, 'req-tenant-100', 'tenant-a', 'Tenant A', 'ENTERPRISE', 'ACTIVE', 1),"
                + "(200, 'req-tenant-200', 'tenant-b', 'Tenant B', 'ENTERPRISE', 'ACTIVE', 1)");
    }

    @Test
    void iamV3MigrationSeedsPlatformTenantSuspendWithZeroDefaultUserAssignments() {
        assertEquals("1", initialSuspendCatalogCount);
        assertEquals("0", initialUserRoleCount);
    }

    @Test
    void suspendResumeTerminateAndLiveAdmissionIsolateTenantAFromTenantB() throws Exception {
        String opJwt = signJwt("42");

        // Both Tenant A and Tenant B are initially ACTIVE.
        assertEquals(200, postAdmission("100").statusCode());
        assertEquals(200, postAdmission("200").statusCode());

        // Suspend Tenant A -> 200, updated_by=42, Outbox event emitted, immediate 403 TENANT_DISABLED for A, B stays 200.
        ResponseEntity<TenantLifecycleApiResponse> susp = lifecycleController.suspend(
                100L, "Bearer " + opJwt, new ReasonRequest("Compliance hold"));
        assertEquals(HttpStatus.OK, susp.getStatusCode());
        assertEquals("SUSPENDED", susp.getBody().data().status());
        assertEquals(2L, susp.getBody().data().version());
        assertEquals("42", queryOne("SELECT updated_by FROM tenant WHERE id=100"));

        HttpResponse<String> aSuspended = postAdmission("100");
        assertEquals(403, aSuspended.statusCode());
        assertEquals("TENANT_DISABLED", JSON.readTree(aSuspended.body()).get("code").asText());
        assertEquals(200, postAdmission("200").statusCode());

        // Resume Tenant A -> 200, immediate 200 admission restored.
        ResponseEntity<TenantLifecycleApiResponse> res = lifecycleController.resume(
                100L, "Bearer " + opJwt, new ReasonRequest("Compliance cleared"));
        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertEquals("ACTIVE", res.getBody().data().status());
        assertEquals(200, postAdmission("100").statusCode());

        // Terminate Tenant A -> TERMINATING, immediate 403 TENANT_DISABLED; finalizeTermination stays fail-closed blocked.
        ResponseEntity<TenantLifecycleApiResponse> term = lifecycleController.terminate(
                100L, "Bearer " + opJwt, new ReasonRequest("Tenant offboarding"));
        assertEquals(HttpStatus.OK, term.getStatusCode());
        assertEquals("TERMINATING", term.getBody().data().status());
        assertEquals(403, postAdmission("100").statusCode());

        BusinessException blocked = assertThrows(BusinessException.class,
                () -> lifecycleService.finalizeTermination(100L, 42L, "Finalize", "trace-fin"));
        assertEquals(CommonErrors.TENANT_TERMINATION_BLOCKED, blocked.error());
        assertEquals("TERMINATING", queryOne("SELECT status FROM tenant WHERE id=100"));
        assertEquals("3", queryOne("SELECT COUNT(*) FROM mq_outbox WHERE tenant_id=100"));
        assertEquals("tenant.tenant.terminating.v1",
                queryOne("SELECT event_type FROM mq_outbox WHERE tenant_id=100 ORDER BY id DESC LIMIT 1"));
        assertEquals("4",
                queryOne("SELECT aggregate_version FROM mq_outbox WHERE tenant_id=100 ORDER BY id DESC LIMIT 1"));
        JsonNode latestPayload = JSON.readTree(
                queryOne("SELECT payload FROM mq_outbox WHERE tenant_id=100 ORDER BY id DESC LIMIT 1"));
        assertEquals("tenant.tenant.terminating.v1", latestPayload.path("eventType").asText());
        assertEquals("ACTIVE", latestPayload.path("data").path("previousStatus").asText());
        assertEquals("TERMINATING", latestPayload.path("data").path("currentStatus").asText());
        assertEquals(42L, latestPayload.path("data").path("actorUserId").asLong());
        assertEquals("Tenant offboarding", latestPayload.path("data").path("reason").asText());
    }

    @Test
    void concurrentOptimisticCasTransitionsCommitExactlyOnceAndProveMysqlOptimisticLockConflict() throws Exception {
        String opJwt = signJwt("42");
        JdbcTenantLifecycleRepository realRepo = new JdbcTenantLifecycleRepository(source);
        CyclicBarrier afterSnapshotRead = new CyclicBarrier(2);
        TenantLifecycleRepository barrierRepo = new TenantLifecycleRepository() {
            @Override
            public Optional<Tenant> findById(Connection connection, long tenantId) throws SQLException {
                Optional<Tenant> snapshot = realRepo.findById(connection, tenantId);
                try {
                    // Force both threads to read (ACTIVE, version=1) before either enters Phase 2 CAS UPDATE.
                    afterSnapshotRead.await(5, TimeUnit.SECONDS);
                } catch (Exception broken) {
                    throw new SQLException("Concurrent snapshot barrier failed", broken);
                }
                return snapshot;
            }

            @Override
            public void compareAndUpdateLifecycle(Connection connection, Tenant tenant,
                    TenantStatus expectedStatus, long expectedVersion, long updatedBy) throws SQLException {
                realRepo.compareAndUpdateLifecycle(connection, tenant, expectedStatus, expectedVersion, updatedBy);
            }
        };
        TenantLifecycleService racyService = new TenantLifecycleService(
                source,
                barrierRepo,
                new JdbcTenantLifecycleEventPublisher(new JdbcOutboxStore(), new AtomicLong(75000L)::incrementAndGet, eventContextProvider),
                new FailClosedTenantTerminationReadinessChecker());
        TenantLifecycleV1Controller racyController = new TenantLifecycleV1Controller(
                new IamPlatformAuthorizationClient(iamRestClient), racyService);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<ResponseEntity<TenantLifecycleApiResponse>> f1 = pool.submit(() ->
                    racyController.suspend(100L, "Bearer " + opJwt, new ReasonRequest("Concurrent suspend")));
            Future<ResponseEntity<TenantLifecycleApiResponse>> f2 = pool.submit(() ->
                    racyController.terminate(100L, "Bearer " + opJwt, new ReasonRequest("Concurrent terminate")));

            List<ResponseEntity<TenantLifecycleApiResponse>> responses = new ArrayList<>();
            responses.add(f1.get(10, TimeUnit.SECONDS));
            responses.add(f2.get(10, TimeUnit.SECONDS));

            ResponseEntity<TenantLifecycleApiResponse> winner = responses.stream()
                    .filter(r -> r.getStatusCode() == HttpStatus.OK)
                    .findFirst().orElseThrow(() -> new AssertionError("Expected exactly 1 OK, got " + responses));
            ResponseEntity<TenantLifecycleApiResponse> loser = responses.stream()
                    .filter(r -> r.getStatusCode() == HttpStatus.CONFLICT)
                    .findFirst().orElseThrow(() -> new AssertionError("Expected exactly 1 CONFLICT, got " + responses));

            assertEquals("OPTIMISTIC_LOCK_CONFLICT", loser.getBody().code());
            assertEquals("2", queryOne("SELECT version FROM tenant WHERE id=100"));
            assertEquals(winner.getBody().data().status(), queryOne("SELECT status FROM tenant WHERE id=100"));
            assertEquals("1", queryOne("SELECT COUNT(*) FROM mq_outbox WHERE tenant_id=100"));
            JsonNode outboxJson = JSON.readTree(queryOne("SELECT payload FROM mq_outbox WHERE tenant_id=100"));
            assertEquals(winner.getBody().data().status(), outboxJson.path("data").path("currentStatus").asText());
            assertEquals(2L, outboxJson.path("aggregateVersion").asLong());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void outboxFailureRollsBackTenantUpdateAtomicallyInRealMySql() throws Exception {
        TenantLifecycleService failingOutboxService = new TenantLifecycleService(
                source,
                new JdbcTenantLifecycleRepository(source),
                (conn, tenant, prev, actor, reason, traceId) -> {
                    throw new SQLException("simulated mysql outbox failure");
                },
                new FailClosedTenantTerminationReadinessChecker());

        assertThrows(SQLException.class,
                () -> failingOutboxService.suspend(100L, 42L, "Should roll back in MySQL", "trace-mysql-rb"));
        assertEquals("ACTIVE", queryOne("SELECT status FROM tenant WHERE id=100"));
        assertEquals("1", queryOne("SELECT version FROM tenant WHERE id=100"));
        assertEquals("0", queryOne("SELECT COUNT(*) FROM mq_outbox WHERE tenant_id=100"));
    }

    @Test
    void deniesUnauthorizedUserAndReturns404ForUnknownTenant() throws Exception {
        String tenantOnlyJwt = signJwt("44");
        ResponseEntity<TenantLifecycleApiResponse> denied = lifecycleController.suspend(
                100L, "Bearer " + tenantOnlyJwt, new ReasonRequest("Unauthorized attempt"));
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode());
        assertEquals("TENANT_ACCESS_DENIED", denied.getBody().code());
        assertEquals("ACTIVE", queryOne("SELECT status FROM tenant WHERE id=100"));
        assertEquals("0", queryOne("SELECT COUNT(*) FROM mq_outbox"));

        String opJwt = signJwt("42");
        ResponseEntity<TenantLifecycleApiResponse> missing = lifecycleController.suspend(
                99999L, "Bearer " + opJwt, new ReasonRequest("Missing tenant"));
        assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
        assertEquals("TENANT_NOT_FOUND", missing.getBody().code());

        HttpResponse<String> missingAdmission = postAdmission("99999");
        assertEquals(404, missingAdmission.statusCode());
        assertEquals("TENANT_NOT_FOUND", JSON.readTree(missingAdmission.body()).get("code").asText());
    }

    private static HttpResponse<String> postAdmission(String tenantId) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(admissionUri)
                .POST(HttpRequest.BodyPublishers.noBody())
                .header("X-Selected-Tenant-Id", tenantId)
                .timeout(Duration.ofSeconds(3))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private static String signJwt(String subject) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(subject)
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .issueTime(Date.from(now.minusSeconds(10)))
                .notBeforeTime(Date.from(now.minusSeconds(10)))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .build();
        SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        signed.sign(new RSASSASigner(signingKey));
        return signed.serialize();
    }

    private static void exec(String sql) throws SQLException {
        try (Connection db = source.getConnection(); var st = db.createStatement()) {
            st.execute(sql);
        }
    }

    private static String queryOne(String sql) throws SQLException {
        return queryOne(source, sql);
    }

    private static String queryOne(MysqlDataSource ds, String sql) throws SQLException {
        try (Connection db = ds.getConnection();
             var st = db.createStatement();
             var rows = st.executeQuery(sql)) {
            assertTrue(rows.next(), "Expected row for: " + sql);
            return rows.getString(1);
        }
    }
}
