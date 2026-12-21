package com.company.alop.tenant.provisioning;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.common.messaging.InternalEventContextAutoConfiguration;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.company.alop.framework.mq.RabbitEventEnvelope;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.tenant.application.provisioning.TenantProvisioningCompletionService;
import com.company.alop.tenant.application.provisioning.TenantProvisioningEventParser;
import com.company.alop.tenant.application.provisioning.TenantProvisioningPolicy;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantProvisioningRepository;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Delivery;
import com.rabbitmq.client.Envelope;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

public final class TenantProvisioningFixture implements AutoCloseable {
    public final JdbcDataSource dataSource = new JdbcDataSource();
    public final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    public final InternalEventContext.Provider provider;
    public final JdbcTenantRepository tenantRepository;
    public final JdbcTenantProvisioningRepository provisioningRepository;
    public final JdbcOutboxStore outboxStore = new JdbcOutboxStore();
    public final AtomicLong ids = new AtomicLong(5000);
    public final ObjectMapper json = new ObjectMapper();

    public TenantProvisioningFixture() throws Exception {
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        tenantRepository = new JdbcTenantRepository(mysqlCompatibleDataSource());
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("tenant",
                Map.of("alop.messaging.internal.service-name", "alop-tenant")));
        context.register(InternalEventContextAutoConfiguration.class);
        context.refresh();
        provider = context.getBean(InternalEventContext.Provider.class);
        Path root = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(root.resolve("spec/alop-v7.0"))) {
            root = root.getParent();
        }
        try (Connection db = dataSource.getConnection(); var statement = db.createStatement()) {
            statement.execute("CREATE ALIAS UTC_TIMESTAMP FOR '"
                    + TenantProvisioningFixture.class.getName() + ".utcTimestamp'");
            for (String module : new String[] {"tenant", "integration"}) {
                String ddl = Files.readString(
                        root.resolve("spec/alop-v7.0/03-database/flyway/" + module + "/V1__init.sql"));
                for (String sql : ddl.split(";")) {
                    if (!sql.isBlank()) {
                        statement.execute(sql);
                    }
                }
            }
            statement.execute("ALTER TABLE tenant ADD COLUMN tenant_create_request_id VARCHAR(128) NOT NULL");
            statement.execute("CREATE UNIQUE INDEX uk_tenant_create_request_id ON tenant(tenant_create_request_id)");
        }
        provisioningRepository = new JdbcTenantProvisioningRepository(
                mysqlCompatibleDataSource(), ids::incrementAndGet);
        seedPackage(1L, "standard", "{\"features\":[\"asset_ledger\",\"billing_core\"]}");
        seedCreatingTenant(42L, "create-42", "acme-42", "Acme Corp", "ENTERPRISE", 1L,
                "Asia/Tokyo", "USD");
    }

    public static Timestamp utcTimestamp(int precision) {
        return Timestamp.from(Instant.now());
    }

    public TenantProvisioningPolicy configuredPolicy() {
        return new TenantProvisioningPolicy("SHARED_SCHEMA", "ds-primary", "cn-east-1", "t-shared");
    }

    public TenantProvisioningPolicy unconfiguredPolicy() {
        return new TenantProvisioningPolicy(null, null, null, null);
    }

    public TenantProvisioningCompletionService completionService(TenantProvisioningPolicy policy) {
        return new TenantProvisioningCompletionService(tenantRepository, provisioningRepository,
                policy, outboxStore, ids::incrementAndGet, provider);
    }

    public com.company.alop.tenant.interfaces.mq.TenantProvisioningConsumer consumer(
            TenantProvisioningPolicy policy) {
        return new com.company.alop.tenant.interfaces.mq.TenantProvisioningConsumer(
                mysqlCompatibleDataSource(), new JdbcInboxDeduplicator(new SnowflakeIdGenerator(21)),
                provider, completionService(policy), "alop-tenant.tenant-provisioning");
    }

    /** Translates H2 MySQL-mode differences (SQLState 23505 -> 1062, DATE_ADD, JSON parameter binding) for unit tests. */
    public DataSource mysqlCompatibleDataSource() {
        return new DelegatingDataSource(dataSource) {
            @Override
            public Connection getConnection() throws SQLException {
                Connection raw = super.getConnection();
                return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                        new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                            try {
                                Object[] effectiveArgs = args;
                                boolean isIdempotencyComplete = false;
                                if ("prepareStatement".equals(method.getName())
                                        && args != null && args.length > 0 && args[0] instanceof String sql) {
                                    String rewritten = sql.replace(
                                            "DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 3650 DAY)",
                                            "DATEADD('DAY', 3650, UTC_TIMESTAMP(3))");
                                    isIdempotencyComplete = rewritten.contains("UPDATE idempotency_record")
                                            && rewritten.contains("response_body=?");
                                    if (!rewritten.equals(sql)) {
                                        effectiveArgs = args.clone();
                                        effectiveArgs[0] = rewritten;
                                    }
                                }
                                Object result = method.invoke(raw, effectiveArgs);
                                final boolean jsonParamAt3 = isIdempotencyComplete;
                                if ("prepareStatement".equals(method.getName()) && result instanceof PreparedStatement stmt) {
                                    return Proxy.newProxyInstance(getClass().getClassLoader(),
                                            new Class<?>[] {PreparedStatement.class}, (p, op, params) -> {
                                                try {
                                                    if (jsonParamAt3 && "setString".equals(op.getName())
                                                            && params != null && params.length == 2
                                                            && Integer.valueOf(3).equals(params[0])
                                                            && params[1] instanceof String jsonText) {
                                                        stmt.setBytes(3, jsonText.getBytes(StandardCharsets.UTF_8));
                                                        return null;
                                                    }
                                                    return op.invoke(stmt, params);
                                                } catch (InvocationTargetException failure) {
                                                    Throwable cause = failure.getCause();
                                                    if (cause instanceof SQLException sql
                                                            && "23505".equals(sql.getSQLState())) {
                                                        String lower = sql.getMessage() == null
                                                                ? "" : sql.getMessage().toLowerCase(java.util.Locale.ROOT);
                                                        throw new SQLException(lower, "23000", 1062, sql);
                                                    }
                                                    throw cause;
                                                }
                                            });
                                }
                                return result;
                            } catch (InvocationTargetException failure) {
                                throw failure.getCause();
                            }
                        });
            }
        };
    }

    public void seedPackage(long id, String code, String capabilityJson) throws SQLException {
        try (Connection db = dataSource.getConnection();
             var statement = db.prepareStatement(
                     "INSERT INTO tenant_package (id, package_code, package_name, status, capability_json) "
                             + "VALUES (?, ?, ?, 'ACTIVE', ?)")) {
            statement.setLong(1, id);
            statement.setString(2, code);
            statement.setString(3, code);
            statement.setBytes(4, capabilityJson.getBytes(StandardCharsets.UTF_8));
            statement.executeUpdate();
        }
    }

    public void updatePackageCapability(long id, String capabilityJson) throws SQLException {
        try (Connection db = dataSource.getConnection();
             var statement = db.prepareStatement(
                     "UPDATE tenant_package SET capability_json=? WHERE id=?")) {
            statement.setBytes(1, capabilityJson.getBytes(StandardCharsets.UTF_8));
            statement.setLong(2, id);
            statement.executeUpdate();
        }
    }

    public void seedCreatingTenant(long id, String requestId, String code, String name, String type,
            long packageId, String timezone, String currency) throws SQLException {
        Tenant tenant = Tenant.creating(id, requestId, code, name, type, packageId, timezone, currency);
        try (Connection db = dataSource.getConnection()) {
            db.setAutoCommit(false);
            tenantRepository.insert(db, tenant);
            db.commit();
        }
    }

    public ObjectNode completedEvent() {
        ObjectNode root = json.createObjectNode();
        root.put("eventId", "iam-completed-1")
                .put("eventType", TenantProvisioningEventParser.COMPLETED)
                .put("eventVersion", "1.0")
                .put("tenantId", "42")
                .put("aggregateType", "Tenant")
                .put("aggregateId", "42")
                .put("aggregateVersion", 0)
                .put("traceId", "trace-42")
                .put("correlationId", "create-42")
                .put("occurredAt", "2026-10-27T00:00:00Z");
        root.putObject("data")
                .put("tenantId", "42")
                .put("adminUserId", 7)
                .put("membershipId", 101)
                .put("adminRoleId", 201)
                .put("tenantCreateRequestId", "create-42");
        return root;
    }

    public ObjectNode failedEvent(String errorCode) {
        ObjectNode root = json.createObjectNode();
        root.put("eventId", "iam-failed-1")
                .put("eventType", TenantProvisioningEventParser.FAILED)
                .put("eventVersion", "1.0")
                .put("tenantId", "42")
                .put("aggregateType", "Tenant")
                .put("aggregateId", "42")
                .put("aggregateVersion", 0)
                .put("traceId", "trace-42")
                .put("correlationId", "create-42")
                .put("occurredAt", "2026-10-27T00:00:00Z");
        root.putObject("data")
                .put("tenantId", "42")
                .put("adminUserId", 7)
                .put("tenantCreateRequestId", "create-42")
                .put("errorCode", errorCode)
                .put("retryable", false);
        return root;
    }

    public void process(TenantProvisioningCompletionService service, ObjectNode event) throws Exception {
        try (Connection db = dataSource.getConnection()) {
            db.setAutoCommit(false);
            try {
                service.handle(db, RabbitEventEnvelope.parse(json.writeValueAsBytes(event)));
                db.commit();
            } catch (SQLException | RuntimeException failure) {
                db.rollback();
                throw failure;
            }
        }
    }

    public Delivery delivery(ObjectNode event) throws Exception {
        String eventId = event.path("eventId").asText();
        String eventType = event.path("eventType").asText();
        String eventVersion = event.path("eventVersion").asText();
        String tenantId = event.path("tenantId").asText();
        return new Delivery(
                new Envelope(19L, false, "alop.events", eventType),
                new AMQP.BasicProperties.Builder()
                        .messageId(eventId)
                        .type(eventType)
                        .headers(Map.of(
                                "eventId", eventId,
                                "eventType", eventType,
                                "eventVersion", eventVersion,
                                "tenantId", tenantId))
                        .build(),
                json.writeValueAsBytes(event));
    }

    public void sql(String sql) throws SQLException {
        try (Connection db = dataSource.getConnection(); var statement = db.createStatement()) {
            statement.execute(sql);
        }
    }

    public String value(String sql) throws SQLException {
        try (Connection db = dataSource.getConnection();
             var statement = db.createStatement();
             var result = statement.executeQuery(sql)) {
            if (!result.next()) {
                throw new AssertionError("No result: " + sql);
            }
            return result.getString(1);
        }
    }

    public int count(String table) throws SQLException {
        return Integer.parseInt(value("SELECT COUNT(*) FROM " + table));
    }

    public ObjectNode outboxPayload() throws Exception {
        var node = json.readTree(value("SELECT payload FROM mq_outbox"));
        return (ObjectNode) (node.isTextual() ? json.readTree(node.textValue()) : node);
    }

    @Override
    public void close() throws Exception {
        context.close();
        try (Connection db = dataSource.getConnection(); var statement = db.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
    }
}
