package com.company.alop.framework.test.support;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.common.messaging.InternalEventContextAutoConfiguration;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.iam.application.service.TenantProvisioningEventParser;
import com.company.alop.iam.application.service.TenantProvisioningService;
import com.company.alop.tenant.application.provisioning.TenantProvisioningCompletionService;
import com.company.alop.tenant.application.provisioning.TenantProvisioningPolicy;
import com.company.alop.tenant.application.security.PlatformActor;
import com.company.alop.tenant.application.service.CreateTenantService;
import com.company.alop.tenant.infrastructure.messaging.JdbcTenantProvisioningRequestedPublisher;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantCreateIdempotencyRepository;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantPackageRepository;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantProvisioningRepository;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantRepository;
import com.company.alop.tenant.interfaces.rest.CreateTenantAcceptedResponse;
import com.company.alop.tenant.interfaces.rest.CreateTenantRequestV2;
import com.company.alop.tenant.interfaces.rest.TenantCreateV2Controller;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mysql.cj.jdbc.MysqlDataSource;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.Delivery;
import com.rabbitmq.client.GetResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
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

/**
 * Real cross-service Tenant v2 provisioning Saga verification over disposable
 * MySQL 8 (separate Tenant and IAM schemas) and RabbitMQ broker queues.
 */
class IntegrationTenantProvisioningIT {
    private static final String EXCHANGE = "alop.events";
    private static final String IAM_QUEUE = "alop-iam.tenant-provisioning";
    private static final String IAM_QUARANTINE = IAM_QUEUE + ".quarantine";
    private static final String TENANT_QUEUE = "alop-tenant.tenant-provisioning";
    private static final String TENANT_QUARANTINE = TENANT_QUEUE + ".quarantine";
    private static final ObjectMapper JSON = new ObjectMapper();

    private static MysqlDataSource tenantSource;
    private static MysqlDataSource iamSource;
    private static com.rabbitmq.client.Connection rabbitConnection;
    private static Channel rabbitChannel;

    private static AnnotationConfigApplicationContext tenantCtx;
    private static AnnotationConfigApplicationContext iamCtx;
    private static InternalEventContext.Provider tenantProvider;
    private static InternalEventContext.Provider iamProvider;

    private static final AtomicLong tenantIds = new AtomicLong(50000L);
    private static final AtomicLong iamIds = new AtomicLong(70000L);
    private static final JdbcOutboxStore outboxStore = new JdbcOutboxStore();

    private static TenantCreateV2Controller tenantController;
    private static com.company.alop.iam.interfaces.mq.TenantProvisioningConsumer iamConsumer;
    private static com.company.alop.tenant.interfaces.mq.TenantProvisioningConsumer tenantConsumer;

    @BeforeAll
    static void initialize() throws Exception {
        String tenantUrl = System.getProperty("alop.mysql.tenantJdbcUrl", System.getProperty("alop.mysql.jdbcUrl"));
        String iamUrl = System.getProperty("alop.mysql.iamJdbcUrl", System.getProperty("alop.mysql.jdbcUrl"));
        String mysqlPassword = System.getProperty("alop.mysql.password");
        if (tenantUrl == null || !tenantUrl.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/alop_[a-z_]+_it(?:\\?.*)?")
                || iamUrl == null || !iamUrl.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/alop_[a-z_]+_it(?:\\?.*)?")
                || mysqlPassword == null) {
            throw new IllegalStateException("Requires disposable loopback MySQL *_it schemas");
        }
        String rabbitHost = System.getProperty("alop.rabbit.host");
        String rabbitPort = System.getProperty("alop.rabbit.port");
        String rabbitUser = System.getProperty("alop.rabbit.username");
        String rabbitPassword = System.getProperty("alop.rabbit.password");
        if (!"127.0.0.1".equals(rabbitHost) || rabbitPort == null || rabbitUser == null || rabbitPassword == null) {
            throw new IllegalStateException("Requires disposable loopback RabbitMQ broker");
        }

        tenantSource = new MysqlDataSource();
        tenantSource.setURL(tenantUrl);
        tenantSource.setUser("root");
        tenantSource.setPassword(mysqlPassword);

        iamSource = new MysqlDataSource();
        iamSource.setURL(iamUrl);
        iamSource.setUser("root");
        iamSource.setPassword(mysqlPassword);

        ConnectionFactory factory = new ConnectionFactory();
        factory.setHost(rabbitHost);
        factory.setPort(Integer.parseInt(rabbitPort));
        factory.setUsername(rabbitUser);
        factory.setPassword(rabbitPassword);
        rabbitConnection = factory.newConnection("alop-provisioning-it");
        rabbitChannel = rabbitConnection.createChannel();
        rabbitChannel.confirmSelect();

        declareTopology(rabbitChannel);

        tenantCtx = new AnnotationConfigApplicationContext();
        tenantCtx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("tenant",
                Map.of("alop.messaging.internal.service-name", "alop-tenant")));
        tenantCtx.register(InternalEventContextAutoConfiguration.class);
        tenantCtx.refresh();
        tenantProvider = tenantCtx.getBean(InternalEventContext.Provider.class);

        iamCtx = new AnnotationConfigApplicationContext();
        iamCtx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("iam",
                Map.of("alop.messaging.internal.service-name", "alop-iam")));
        iamCtx.register(InternalEventContextAutoConfiguration.class);
        iamCtx.refresh();
        iamProvider = iamCtx.getBean(InternalEventContext.Provider.class);

        CreateTenantService createTenantService = new CreateTenantService(
                tenantSource,
                new JdbcTenantRepository(tenantSource),
                new JdbcTenantPackageRepository(tenantSource),
                new JdbcTenantCreateIdempotencyRepository(tenantSource),
                tenantIds::incrementAndGet,
                tenantIds::incrementAndGet,
                new JdbcTenantProvisioningRequestedPublisher(outboxStore, tenantIds::incrementAndGet, tenantProvider));
        tenantController = new TenantCreateV2Controller(
                (auth, perm) -> {
                    assertEquals("Bearer valid-platform-jwt", auth);
                    assertEquals("platform:tenant:create", perm);
                    return new PlatformActor(9999L);
                },
                createTenantService);

        TenantProvisioningService iamService = new TenantProvisioningService(
                new com.company.alop.iam.infrastructure.persistence.repository.JdbcTenantProvisioningRepository(
                        iamSource, iamIds::incrementAndGet),
                outboxStore, iamIds::incrementAndGet, iamProvider);
        iamConsumer = new com.company.alop.iam.interfaces.mq.TenantProvisioningConsumer(
                iamSource, new JdbcInboxDeduplicator(new SnowflakeIdGenerator(11)),
                iamProvider, iamService, IAM_QUEUE);

        tenantConsumer = buildTenantConsumer(
                new TenantProvisioningPolicy("SHARED_SCHEMA", "ds-primary", "cn-east-1", "alop"));
    }

    @AfterAll
    static void shutdown() throws Exception {
        if (rabbitChannel != null && rabbitChannel.isOpen()) {
            rabbitChannel.close();
        }
        if (rabbitConnection != null && rabbitConnection.isOpen()) {
            rabbitConnection.close();
        }
        if (tenantCtx != null) {
            tenantCtx.close();
        }
        if (iamCtx != null) {
            iamCtx.close();
        }
    }

    @BeforeEach
    void resetState() throws Exception {
        for (String table : List.of("mq_inbox", "mq_outbox", "integration_task", "idempotency_record",
                "tenant_quota", "tenant_feature", "tenant_route", "tenant_config", "tenant_branding",
                "support_session", "tenant", "tenant_package")) {
            exec(tenantSource, "DELETE FROM " + table);
        }
        for (String table : List.of("mq_inbox", "mq_outbox", "integration_task",
                "user_role", "role_permission", "role", "tenant_user_membership", "permission", "platform_user")) {
            exec(iamSource, "DELETE FROM " + table);
        }
        exec(tenantSource, "INSERT INTO tenant_package (id, package_code, package_name, status, capability_json) "
                + "VALUES (1, 'standard', 'Standard', 'ACTIVE', '{\"features\":[\"asset_ledger\",\"billing_core\"]}')");
        exec(iamSource, "INSERT INTO platform_user (id, username, password_hash, status) "
                + "VALUES (7, 'tenant-admin', 'unused-hash', 'ACTIVE')");
        exec(iamSource, "INSERT INTO permission VALUES "
                + "(1, 'tenant:user:manage', 'Users', 'tenant'),"
                + "(2, 'tenant:role:manage', 'Roles', 'tenant'),"
                + "(3, 'organization:team:manage', 'Teams', 'organization'),"
                + "(4, 'payment:execute', 'Payments', 'payment')");

        for (String queue : List.of(IAM_QUEUE, IAM_QUARANTINE, TENANT_QUEUE, TENANT_QUARANTINE)) {
            rabbitChannel.queuePurge(queue);
        }
    }

    @Test
    void endToEndAuthorizedRequestProvisionsIamAdminInitializesBaselineAndActivatesTenant() throws Exception {
        ResponseEntity<?> accepted = tenantController.create("idem-e2e-001", "Bearer valid-platform-jwt",
                new CreateTenantRequestV2("acme-e2e", "Acme E2E", "ENTERPRISE", "standard",
                        7L, "request-e2e-001", "Asia/Tokyo", "USD"));

        assertEquals(HttpStatus.ACCEPTED, accepted.getStatusCode());
        CreateTenantAcceptedResponse body = assertInstanceOf(CreateTenantAcceptedResponse.class, accepted.getBody());
        assertEquals("CREATING", body.status());
        assertEquals(0L, body.version());
        long tenantId = body.tenantId();
        assertEquals("CREATING", queryOne(tenantSource, "SELECT status FROM tenant WHERE id=" + tenantId));

        List<JdbcOutboxStore.Claim> tenantClaims = publishPendingOutbox(tenantSource, "tenant-publisher");
        assertEquals(1, tenantClaims.size());
        assertEquals("tenant.provisioning.requested.v1", tenantClaims.get(0).eventType());
        assertEquals("PUBLISHED", queryOne(tenantSource, "SELECT status FROM mq_outbox WHERE id=" + tenantClaims.get(0).id()));

        assertTrue(consumeOne(IAM_QUEUE, iamConsumer::handle));
        assertEquals("1", queryOne(iamSource,
                "SELECT COUNT(*) FROM tenant_user_membership WHERE tenant_id=" + tenantId + " AND user_id=7 AND status='ACTIVE'"));
        assertEquals("1", queryOne(iamSource,
                "SELECT COUNT(*) FROM role WHERE tenant_id=" + tenantId + " AND role_code='TENANT_ADMIN' AND status='ACTIVE'"));
        assertEquals("3", queryOne(iamSource, "SELECT COUNT(*) FROM role_permission"));
        assertEquals("3", queryOne(iamSource,
                "SELECT COUNT(*) FROM role_permission rp JOIN permission p ON p.id=rp.permission_id "
                        + "WHERE p.permission_code IN ('tenant:user:manage','tenant:role:manage','organization:team:manage')"));
        assertEquals("0", queryOne(iamSource,
                "SELECT COUNT(*) FROM role_permission rp JOIN permission p ON p.id=rp.permission_id "
                        + "WHERE p.permission_code='payment:execute'"));
        assertEquals("1", queryOne(iamSource, "SELECT COUNT(*) FROM user_role WHERE tenant_id=" + tenantId));
        assertEquals("PROCESSED", queryOne(iamSource, "SELECT status FROM mq_inbox"));

        List<JdbcOutboxStore.Claim> iamClaims = publishPendingOutbox(iamSource, "iam-publisher");
        assertEquals(1, iamClaims.size());
        assertEquals("iam.tenant.provisioning.completed.v1", iamClaims.get(0).eventType());

        assertTrue(consumeOne(TENANT_QUEUE, tenantConsumer::handle));
        assertEquals("ACTIVE", queryOne(tenantSource, "SELECT status FROM tenant WHERE id=" + tenantId));
        assertEquals("1", queryOne(tenantSource, "SELECT version FROM tenant WHERE id=" + tenantId));
        assertEquals("Asia/Tokyo", queryOne(tenantSource, "SELECT timezone FROM tenant WHERE id=" + tenantId));
        assertEquals("USD", queryOne(tenantSource, "SELECT currency FROM tenant WHERE id=" + tenantId));
        assertEquals("1", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_quota WHERE tenant_id=" + tenantId + " AND max_users=100"));
        assertEquals("2", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_feature WHERE tenant_id=" + tenantId + " AND enabled=1"));
        assertEquals("1", queryOne(tenantSource,
                "SELECT COUNT(*) FROM tenant_route WHERE tenant_id=" + tenantId
                        + " AND route_type='SHARED_SCHEMA' AND datasource_key='ds-primary' AND status='ACTIVE'"));
        assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_config"));
        assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_branding"));
        assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM support_session"));
        assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM integration_task"));
        assertEquals("0", queryOne(iamSource, "SELECT COUNT(*) FROM integration_task"));

        assertEquals("1", queryOne(tenantSource, "SELECT COUNT(*) FROM mq_outbox WHERE event_type='tenant.tenant.created.v1'"));
        JsonNode created = JSON.readTree(queryOne(tenantSource,
                "SELECT payload FROM mq_outbox WHERE event_type='tenant.tenant.created.v1'"));
        assertEquals("1.0", created.path("eventVersion").asText());
        assertEquals(1L, created.path("aggregateVersion").asLong());
        assertEquals(Long.toString(tenantId), created.path("data").path("tenantId").asText());
        assertEquals(7L, created.path("data").path("adminUserId").asLong());
        assertEquals("acme-e2e", created.path("data").path("tenantCode").asText());
        assertEquals("Asia/Tokyo", created.path("data").path("timezone").asText());
        assertEquals("USD", created.path("data").path("currency").asText());

        // Duplicate delivery across RabbitMQ on both IAM and Tenant consumers must be a no-op.
        publishClaimToRabbit(tenantClaims.get(0));
        assertTrue(consumeOne(IAM_QUEUE, iamConsumer::handle));
        assertEquals("1", queryOne(iamSource, "SELECT COUNT(*) FROM tenant_user_membership"));
        assertEquals("1", queryOne(iamSource, "SELECT COUNT(*) FROM mq_outbox"));

        publishClaimToRabbit(iamClaims.get(0));
        assertTrue(consumeOne(TENANT_QUEUE, tenantConsumer::handle));
        assertEquals("1", queryOne(tenantSource, "SELECT version FROM tenant WHERE id=" + tenantId));
        assertEquals("1", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_quota"));
        assertEquals("1", queryOne(tenantSource, "SELECT COUNT(*) FROM mq_outbox WHERE event_type='tenant.tenant.created.v1'"));
    }

    @Test
    void disabledAdminUserKeepsTenantCreatingAndRecordsManualTasksInBothServices() throws Exception {
        exec(iamSource, "UPDATE platform_user SET status='DISABLED' WHERE id=7");
        ResponseEntity<?> accepted = tenantController.create("idem-e2e-002", "Bearer valid-platform-jwt",
                new CreateTenantRequestV2("acme-disabled", "Acme Disabled", "ENTERPRISE", "standard",
                        7L, "request-e2e-002", "Asia/Shanghai", "CNY"));
        long tenantId = assertInstanceOf(CreateTenantAcceptedResponse.class, accepted.getBody()).tenantId();

        publishPendingOutbox(tenantSource, "tenant-publisher");
        assertTrue(consumeOne(IAM_QUEUE, iamConsumer::handle));
        assertEquals("0", queryOne(iamSource, "SELECT COUNT(*) FROM tenant_user_membership"));
        assertEquals("1", queryOne(iamSource,
                "SELECT COUNT(*) FROM integration_task WHERE task_type='TENANT_PROVISIONING' AND manual_required=1 "
                        + "AND last_error_code='TENANT_ADMIN_USER_UNAVAILABLE'"));

        List<JdbcOutboxStore.Claim> iamClaims = publishPendingOutbox(iamSource, "iam-publisher");
        assertEquals(1, iamClaims.size());
        assertEquals("iam.tenant.provisioning.failed.v1", iamClaims.get(0).eventType());

        assertTrue(consumeOne(TENANT_QUEUE, tenantConsumer::handle));
        assertEquals("CREATING", queryOne(tenantSource, "SELECT status FROM tenant WHERE id=" + tenantId));
        assertEquals("0", queryOne(tenantSource, "SELECT version FROM tenant WHERE id=" + tenantId));
        assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_quota"));
        assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM mq_outbox WHERE event_type='tenant.tenant.created.v1'"));
        assertEquals("1", queryOne(tenantSource,
                "SELECT COUNT(*) FROM integration_task WHERE task_type='TENANT_PROVISIONING' AND business_id=" + tenantId
                        + " AND manual_required=1 AND last_error_code='TENANT_ADMIN_USER_UNAVAILABLE'"));
    }

    @Test
    void missingRoutePolicyKeepsTenantCreatingAndRecordsManualTask() throws Exception {
        ResponseEntity<?> accepted = tenantController.create("idem-e2e-003", "Bearer valid-platform-jwt",
                new CreateTenantRequestV2("acme-noroute", "Acme NoRoute", "ENTERPRISE", "standard",
                        7L, "request-e2e-003", "Asia/Shanghai", "CNY"));
        long tenantId = assertInstanceOf(CreateTenantAcceptedResponse.class, accepted.getBody()).tenantId();

        publishPendingOutbox(tenantSource, "tenant-publisher");
        assertTrue(consumeOne(IAM_QUEUE, iamConsumer::handle));
        publishPendingOutbox(iamSource, "iam-publisher");

        var unconfiguredConsumer = buildTenantConsumer(new TenantProvisioningPolicy(null, null, null, null));
        assertTrue(consumeOne(TENANT_QUEUE, unconfiguredConsumer::handle));

        assertEquals("CREATING", queryOne(tenantSource, "SELECT status FROM tenant WHERE id=" + tenantId));
        assertEquals("0", queryOne(tenantSource, "SELECT version FROM tenant WHERE id=" + tenantId));
        assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_quota"));
        assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_route"));
        assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM mq_outbox WHERE event_type='tenant.tenant.created.v1'"));
        assertEquals("1", queryOne(tenantSource,
                "SELECT COUNT(*) FROM integration_task WHERE business_id=" + tenantId
                        + " AND manual_required=1 AND last_error_code='TENANT_PROVISIONING_ROUTE_UNAVAILABLE'"));
    }

    @Test
    void outboxRetryAndDeadTransitionAtomicallyCreateActionableIntegrationTask() throws Exception {
        tenantController.create("idem-e2e-004", "Bearer valid-platform-jwt",
                new CreateTenantRequestV2("acme-dead", "Acme Dead", "ENTERPRISE", "standard",
                        7L, "request-e2e-004", "Asia/Shanghai", "CNY"));

        JdbcOutboxStore.Claim firstClaim;
        try (Connection db = tenantSource.getConnection()) {
            db.setAutoCommit(false);
            List<JdbcOutboxStore.Claim> claims = outboxStore.claim(db, "retry-worker", 10, 30);
            assertEquals(1, claims.size());
            firstClaim = claims.get(0);
            db.commit();
        }
        try (Connection db = tenantSource.getConnection()) {
            db.setAutoCommit(false);
            outboxStore.scheduleRetry(db, firstClaim, 1);
            db.commit();
        }
        assertEquals("RETRY", queryOne(tenantSource, "SELECT status FROM mq_outbox WHERE id=" + firstClaim.id()));
        assertEquals("1", queryOne(tenantSource, "SELECT retry_count FROM mq_outbox WHERE id=" + firstClaim.id()));
        assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM integration_task"));

        // Expire retry window and transition to DEAD + IntegrationTask in one transaction.
        exec(tenantSource, "UPDATE mq_outbox SET next_retry_at=DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 5 SECOND) WHERE id=" + firstClaim.id());
        JdbcOutboxStore.Claim secondClaim;
        try (Connection db = tenantSource.getConnection()) {
            db.setAutoCommit(false);
            List<JdbcOutboxStore.Claim> claims = outboxStore.claim(db, "retry-worker", 10, 30);
            assertEquals(1, claims.size());
            secondClaim = claims.get(0);
            db.commit();
        }

        // Verify markDead never leaves an orphan DEAD row when integration_task insert fails.
        exec(tenantSource, "CREATE TRIGGER fail_dead_task BEFORE INSERT ON integration_task "
                + "FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='injected task failure'");
        try (Connection db = tenantSource.getConnection()) {
            db.setAutoCommit(false);
            assertThrows(SQLException.class, () -> outboxStore.markDead(
                    db, secondClaim, tenantIds.incrementAndGet(), "RABBIT_PUBLISH_EXHAUSTED", "Broker unavailable"));
            db.rollback();
        } finally {
            exec(tenantSource, "DROP TRIGGER fail_dead_task");
        }
        assertEquals("CLAIMED", queryOne(tenantSource, "SELECT status FROM mq_outbox WHERE id=" + secondClaim.id()));
        assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM integration_task"));

        try (Connection db = tenantSource.getConnection()) {
            db.setAutoCommit(false);
            outboxStore.markDead(db, secondClaim, tenantIds.incrementAndGet(),
                    "RABBIT_PUBLISH_EXHAUSTED", "Broker confirmation failed after max retries");
            db.commit();
        }
        assertEquals("DEAD", queryOne(tenantSource, "SELECT status FROM mq_outbox WHERE id=" + secondClaim.id()));
        assertEquals("2", queryOne(tenantSource, "SELECT retry_count FROM mq_outbox WHERE id=" + secondClaim.id()));
        assertEquals("1", queryOne(tenantSource,
                "SELECT COUNT(*) FROM integration_task WHERE task_type='OUTBOX_DELIVERY' AND business_type='OUTBOX' "
                        + "AND event_id='" + secondClaim.eventId() + "' AND status='OPEN' AND manual_required=1 "
                        + "AND last_error_code='RABBIT_PUBLISH_EXHAUSTED'"));
    }

    @Test
    void transientTenantOutboxFailureRollsBackRequeuesOverRabbitAndRecovers() throws Exception {
        ResponseEntity<?> accepted = tenantController.create("idem-e2e-005", "Bearer valid-platform-jwt",
                new CreateTenantRequestV2("acme-recover", "Acme Recover", "ENTERPRISE", "standard",
                        7L, "request-e2e-005", "Asia/Shanghai", "CNY"));
        long tenantId = assertInstanceOf(CreateTenantAcceptedResponse.class, accepted.getBody()).tenantId();

        publishPendingOutbox(tenantSource, "tenant-publisher");
        assertTrue(consumeOne(IAM_QUEUE, iamConsumer::handle));
        publishPendingOutbox(iamSource, "iam-publisher");

        exec(tenantSource, "CREATE TRIGGER fail_tenant_created_outbox BEFORE INSERT ON mq_outbox "
                + "FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='injected tenant outbox failure'");
        try {
            assertFalse(consumeOne(TENANT_QUEUE, tenantConsumer::handle));
            assertEquals("CREATING", queryOne(tenantSource, "SELECT status FROM tenant WHERE id=" + tenantId));
            assertEquals("0", queryOne(tenantSource, "SELECT version FROM tenant WHERE id=" + tenantId));
            assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_quota"));
            assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_feature"));
            assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_route"));
            assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM mq_inbox"));
            assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM mq_outbox WHERE event_type='tenant.tenant.created.v1'"));
        } finally {
            exec(tenantSource, "DROP TRIGGER fail_tenant_created_outbox");
        }

        // RabbitMQ requeued the completion delivery; consuming again activates the tenant atomically.
        assertTrue(consumeOne(TENANT_QUEUE, tenantConsumer::handle));
        assertEquals("ACTIVE", queryOne(tenantSource, "SELECT status FROM tenant WHERE id=" + tenantId));
        assertEquals("1", queryOne(tenantSource, "SELECT version FROM tenant WHERE id=" + tenantId));
        assertEquals("1", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_quota WHERE tenant_id=" + tenantId));
        assertEquals("2", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_feature WHERE tenant_id=" + tenantId));
        assertEquals("1", queryOne(tenantSource, "SELECT COUNT(*) FROM tenant_route WHERE tenant_id=" + tenantId));
        assertEquals("PROCESSED", queryOne(tenantSource, "SELECT status FROM mq_inbox"));
        assertEquals("1", queryOne(tenantSource, "SELECT COUNT(*) FROM mq_outbox WHERE event_type='tenant.tenant.created.v1'"));
    }

    @Test
    void poisonMessageRoutesToQuarantineQueueWithoutTouchingInbox() throws Exception {
        byte[] poison = "{\"not\":\"valid-envelope\"}".getBytes(StandardCharsets.UTF_8);
        rabbitChannel.basicPublish(EXCHANGE,
                com.company.alop.tenant.application.provisioning.TenantProvisioningEventParser.COMPLETED,
                new AMQP.BasicProperties.Builder().messageId("poison-1").type("iam.tenant.provisioning.completed.v1").build(),
                poison);
        rabbitChannel.waitForConfirmsOrDie(5000);

        assertFalse(consumeOne(TENANT_QUEUE, tenantConsumer::handle));
        assertEquals("0", queryOne(tenantSource, "SELECT COUNT(*) FROM mq_inbox"));

        GetResponse quarantined = pollQueue(TENANT_QUARANTINE);
        assertNotNull(quarantined, "Poison message must be dead-lettered to quarantine queue");
        assertEquals("poison-1", quarantined.getProps().getMessageId());
        rabbitChannel.basicAck(quarantined.getEnvelope().getDeliveryTag(), false);
    }

    private static com.company.alop.tenant.interfaces.mq.TenantProvisioningConsumer buildTenantConsumer(
            TenantProvisioningPolicy policy) {
        TenantProvisioningCompletionService completionService = new TenantProvisioningCompletionService(
                new JdbcTenantRepository(tenantSource),
                new JdbcTenantProvisioningRepository(tenantSource, tenantIds::incrementAndGet),
                policy, outboxStore, tenantIds::incrementAndGet, tenantProvider);
        return new com.company.alop.tenant.interfaces.mq.TenantProvisioningConsumer(
                tenantSource, new JdbcInboxDeduplicator(new SnowflakeIdGenerator(12)),
                tenantProvider, completionService, TENANT_QUEUE);
    }

    private static void declareTopology(Channel channel) throws Exception {
        channel.exchangeDeclare(EXCHANGE, "topic", true);
        channel.queueDeclare(IAM_QUARANTINE, true, false, false, null);
        channel.queueDeclare(IAM_QUEUE, true, false, false, Map.of(
                "x-dead-letter-exchange", "",
                "x-dead-letter-routing-key", IAM_QUARANTINE));
        channel.queueBind(IAM_QUEUE, EXCHANGE, TenantProvisioningEventParser.REQUESTED);

        channel.queueDeclare(TENANT_QUARANTINE, true, false, false, null);
        channel.queueDeclare(TENANT_QUEUE, true, false, false, Map.of(
                "x-dead-letter-exchange", "",
                "x-dead-letter-routing-key", TENANT_QUARANTINE));
        channel.queueBind(TENANT_QUEUE, EXCHANGE,
                com.company.alop.tenant.application.provisioning.TenantProvisioningEventParser.COMPLETED);
        channel.queueBind(TENANT_QUEUE, EXCHANGE,
                com.company.alop.tenant.application.provisioning.TenantProvisioningEventParser.FAILED);
    }

    private static List<JdbcOutboxStore.Claim> publishPendingOutbox(MysqlDataSource source, String worker)
            throws Exception {
        List<JdbcOutboxStore.Claim> claims;
        try (Connection db = source.getConnection()) {
            db.setAutoCommit(false);
            claims = outboxStore.claim(db, worker, 20, 30);
            db.commit();
        }
        for (JdbcOutboxStore.Claim claim : claims) {
            publishClaimToRabbit(claim);
            try (Connection db = source.getConnection()) {
                db.setAutoCommit(false);
                outboxStore.markPublished(db, claim);
                db.commit();
            }
        }
        return claims;
    }

    private static void publishClaimToRabbit(JdbcOutboxStore.Claim claim) throws Exception {
        AMQP.BasicProperties props = new AMQP.BasicProperties.Builder()
                .messageId(claim.eventId())
                .type(claim.eventType())
                .contentType("application/json")
                .deliveryMode(2)
                .headers(Map.of(
                        "eventId", claim.eventId(),
                        "eventType", claim.eventType(),
                        "eventVersion", claim.eventVersion(),
                        "tenantId", Long.toString(claim.tenantId())))
                .build();
        rabbitChannel.basicPublish(EXCHANGE, claim.eventType(), props,
                claim.payloadJson().getBytes(StandardCharsets.UTF_8));
        rabbitChannel.waitForConfirmsOrDie(5000);
    }

    @FunctionalInterface
    private interface DeliveryConsumer {
        boolean handle(Channel channel, Delivery delivery) throws Exception;
    }

    private static boolean consumeOne(String queue, DeliveryConsumer consumer) throws Exception {
        GetResponse response = pollQueue(queue);
        assertNotNull(response, "Expected message in queue " + queue);
        Delivery delivery = new Delivery(response.getEnvelope(), response.getProps(), response.getBody());
        return consumer.handle(rabbitChannel, delivery);
    }

    private static GetResponse pollQueue(String queue) throws Exception {
        long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            GetResponse response = rabbitChannel.basicGet(queue, false);
            if (response != null) {
                return response;
            }
            Thread.sleep(50L);
        }
        return null;
    }

    private static void exec(MysqlDataSource source, String sql) throws SQLException {
        try (Connection db = source.getConnection(); var statement = db.createStatement()) {
            statement.execute(sql);
        }
    }

    private static String queryOne(MysqlDataSource source, String sql) throws SQLException {
        try (Connection db = source.getConnection();
             var statement = db.createStatement();
             var result = statement.executeQuery(sql)) {
            assertTrue(result.next(), "Expected result for: " + sql);
            return result.getString(1);
        }
    }
}
