package cc.ivera.alop.operations.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.operations.api.dto.WorkOrderDto;
import cc.ivera.alop.operations.api.enums.HandoverType;
import cc.ivera.alop.operations.api.enums.WorkOrderPriority;
import cc.ivera.alop.operations.api.enums.WorkOrderType;
import cc.ivera.alop.operations.application.command.OperationsCommandHandler;
import cc.ivera.alop.operations.application.command.OperationsCommands;
import cc.ivera.alop.operations.application.query.OperationsQueryHandler;
import cc.ivera.alop.operations.domain.event.WorkOrderCreatedEvent;
import cc.ivera.alop.operations.domain.event.WorkOrderSlaViolatedEvent;
import cc.ivera.alop.operations.domain.handoveroperation.HandoverOperation;
import cc.ivera.alop.operations.domain.service.OperationsDomainService;
import cc.ivera.alop.operations.domain.workorder.OperationWorkOrder;
import cc.ivera.alop.operations.infrastructure.client.HttpOperationsClient;
import cc.ivera.alop.operations.infrastructure.integration.OperationsClientAdapter;
import cc.ivera.alop.operations.infrastructure.integration.OperationsEventEnvelopeSerializer;
import cc.ivera.alop.operations.infrastructure.integration.OutboxOperationsEventPublisher;
import cc.ivera.alop.operations.infrastructure.mq.OperationsEventRouter;
import cc.ivera.alop.operations.infrastructure.persistence.repository.MybatisOperationsRepository;
import cc.ivera.alop.operations.interfaces.internal.OperationsInternalController;
import cc.ivera.alop.operations.interfaces.mq.OperationsInboundEventHandler;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class OperationsInfrastructureTest {

  private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");

  private static JdbcDataSource newDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:ops_infra_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE operation_work_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, work_order_no VARCHAR(64) NOT NULL, work_order_type VARCHAR(32) NOT NULL, resource_unit_id BIGINT NULL, customer_id BIGINT NULL, agreement_id BIGINT NULL, external_ticket_id VARCHAR(128) NULL, priority VARCHAR(16) NOT NULL, status VARCHAR(32) NOT NULL, assignee_id BIGINT NULL, sla_due_at TIMESTAMP NULL, description VARCHAR(1024) NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE operation_work_order_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, work_order_id BIGINT NOT NULL, action VARCHAR(32) NOT NULL, from_status VARCHAR(32) NULL, to_status VARCHAR(32) NULL, operator_id BIGINT NULL, remark VARCHAR(512) NULL, occurred_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE renovation_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, renovation_no VARCHAR(64) NOT NULL, resource_unit_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, reason VARCHAR(512) NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE maintenance_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, maintenance_no VARCHAR(64) NOT NULL, resource_unit_id BIGINT NOT NULL, emergency TINYINT NOT NULL DEFAULT 0, planned_start TIMESTAMP NULL, planned_end TIMESTAMP NULL, status VARCHAR(32) NOT NULL, problem VARCHAR(1024) NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE complaint (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, complaint_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, work_order_id BIGINT NULL, category VARCHAR(64) NOT NULL, description VARCHAR(1024) NOT NULL, status VARCHAR(32) NOT NULL, resolution VARCHAR(1024) NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE handover_operation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, handover_no VARCHAR(64) NOT NULL, agreement_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, handover_type VARCHAR(16) NOT NULL, status VARCHAR(32) NOT NULL, water_reading DECIMAL(18,2) NULL, electricity_reading DECIMAL(18,2) NULL, utility_settled TINYINT NOT NULL DEFAULT 0, fixed_utility_mode TINYINT NOT NULL DEFAULT 0, parking_space_no VARCHAR(64) NULL, vehicle_plate_no VARCHAR(32) NULL, access_device_status VARCHAR(128) NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE handover_evidence (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, handover_id BIGINT NOT NULL, evidence_type VARCHAR(32) NOT NULL, evidence_value VARCHAR(512) NOT NULL, file_id BIGINT NULL)");
      st.execute("CREATE TABLE conflict_task (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, task_no VARCHAR(64) NOT NULL, resource_unit_id BIGINT NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, conflict_start TIMESTAMP NOT NULL, conflict_end TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, resolution VARCHAR(512) NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload VARCHAR(4096) NOT NULL, status VARCHAR(16) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, published_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(16) NOT NULL, processed_at TIMESTAMP NULL, error_message VARCHAR(1024) NULL, CONSTRAINT uk_inbox UNIQUE (tenant_id, consumer_group, event_id))");
    }
    return ds;
  }

  @Test
  void mybatisRepositoryPersistsAggregatesAndEnforcesOptimisticCas() throws Exception {
    JdbcDataSource ds = newDb();
    AtomicLong ids = new AtomicLong(1000L);
    MybatisOperationsRepository repo = new MybatisOperationsRepository(ds, ids::incrementAndGet);

    OperationWorkOrder wo = OperationWorkOrder.create(1L, 10L, "WO-001", WorkOrderType.REPAIR,
        900L, 300L, 200L, "EXT-1", WorkOrderPriority.HIGH, NOW.plus(Duration.ofHours(8)),
        "AC leak", NOW);
    repo.save(wo);
    OperationWorkOrder loaded = repo.findWorkOrder(10L, 1L).orElseThrow();
    assertEquals("OPEN", loaded.status.name());
    assertEquals("EXT-1", repo.findByExternalTicketId(10L, "EXT-1").orElseThrow().externalTicketId);
    loaded.assign(42L, NOW);
    repo.save(loaded);
    assertEquals("ASSIGNED", repo.findWorkOrder(10L, 1L).orElseThrow().status.name());
    assertEquals(1, repo.findWorkOrder(10L, 1L).orElseThrow().version);
    assertTrue(repo.findOpenWorkOrders(10L).size() == 1);
    assertTrue(repo.findWorkOrder(20L, 1L).isEmpty());

    OperationWorkOrder stale = OperationWorkOrder.rehydrate(1L, 10L, "WO-001", WorkOrderType.REPAIR,
        900L, 300L, 200L, "EXT-1", WorkOrderPriority.HIGH,
        cc.ivera.alop.operations.api.enums.WorkOrderStatus.ASSIGNED, 42L,
        NOW.plus(Duration.ofHours(8)), "AC leak", 1, NOW, NOW);
    assertThrows(BusinessException.class, () -> repo.save(stale));

    var renovation = cc.ivera.alop.operations.domain.renovation.RenovationOrder.create(
        2L, 10L, "REN-001", 900L, NOW.plus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(3)), "k");
    repo.save(renovation);
    var loadedReno = repo.findRenovation(10L, 2L).orElseThrow();
    loadedReno.submit();
    repo.save(loadedReno);
    assertEquals("PENDING_APPROVAL", repo.findRenovation(10L, 2L).orElseThrow().status.name());
    assertEquals(1, repo.findByResource(10L, 900L).size());

    var maintenance = cc.ivera.alop.operations.domain.maintenance.MaintenanceOrder.create(
        3L, 10L, "MNT-001", 900L, true, NOW, NOW.plus(Duration.ofHours(1)), "leak", false, false);
    repo.save(maintenance);
    var loadedM = repo.findMaintenance(10L, 3L).orElseThrow();
    loadedM.start();
    repo.save(loadedM);
    assertEquals("IN_PROGRESS", repo.findMaintenance(10L, 3L).orElseThrow().status.name());

    var complaint = cc.ivera.alop.operations.domain.customerissue.Complaint.create(
        4L, 10L, "CMP-001", 300L, 1L, "NOISE", "noise", NOW);
    repo.save(complaint);
    var loadedC = repo.findComplaint(10L, 4L).orElseThrow();
    loadedC.startProcessing();
    repo.save(loadedC);
    assertEquals(1, repo.findComplaintsByCustomer(10L, 300L).size());

    var handover = HandoverOperation.create(5L, 10L, "HO-001", 200L, 900L,
        HandoverType.MOVE_IN, false);
    repo.save(handover);
    var loadedH = repo.findHandover(10L, 5L).orElseThrow();
    loadedH.start();
    loadedH.recordWaterReading(new BigDecimal("10.00"), 501L);
    loadedH.recordElectricityReading(new BigDecimal("20.00"), 502L);
    repo.save(loadedH);
    var persistedH = repo.findHandover(10L, 5L).orElseThrow();
    assertEquals(2, persistedH.evidence.size());
    assertEquals(new BigDecimal("10.00"), persistedH.waterReading);

    var task = cc.ivera.alop.operations.domain.conflicttask.ConflictTask.create(
        6L, 10L, "CT-001", 900L, "RENOVATION", 2L, NOW, NOW.plus(Duration.ofHours(2)));
    repo.save(task);
    var loadedT = repo.findConflictTask(10L, 6L).orElseThrow();
    loadedT.resolve("rescheduled");
    repo.save(loadedT);
    assertEquals("RESOLVED", repo.findConflictTask(10L, 6L).orElseThrow().status.name());
    assertTrue(repo.findOpenByResource(10L, 900L).isEmpty());
  }

  @Test
  void eventEnvelopeOutboxRouterAndInboxWork() throws Exception {
    WorkOrderSlaViolatedEvent slaEvent = new WorkOrderSlaViolatedEvent(
        1L, 10L, "REPAIR", 42L, "RESOLUTION_DUE", "1:SLA_DUE:due", NOW);
    String json = OperationsEventEnvelopeSerializer.serialize("evt-1", "trace-1", slaEvent);
    assertTrue(json.contains("\"eventType\":\"operations.work-order.sla-violated.v1\""));
    assertTrue(json.contains("\"aggregateType\":\"OperationWorkOrder\""));
    assertTrue(json.contains("\"workOrderId\":1"));
    assertTrue(json.contains("\"assigneeUserId\":42"));

    JdbcDataSource ds = newDb();
    var factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    var provider = (InternalEventContext.Provider) factory.invoke(null, "alop-operations");
    AtomicLong ids = new AtomicLong(5000L);
    OutboxOperationsEventPublisher publisher = new OutboxOperationsEventPublisher(
        ds, new JdbcOutboxStore(), provider, ids::incrementAndGet);
    publisher.publish(List.of(new WorkOrderCreatedEvent(1L, 10L, "WO-001", "REPAIR",
        900L, 300L, "HIGH", NOW.plus(Duration.ofHours(1)), NOW)));
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(1), MAX(event_type) FROM mq_outbox")) {
      rs.next();
      assertEquals(1, rs.getInt(1));
      assertEquals("operations.work-order.created.v1", rs.getString(2));
    }

    AtomicInteger routed = new AtomicInteger();
    OperationsEventRouter router = new OperationsEventRouter()
        .register("agreement.agreement.signed.v1", payload -> routed.incrementAndGet());
    assertTrue(router.route("agreement.agreement.signed.v1", "{}"));
    assertFalse(router.route("unknown.event", "{}"));
    assertEquals(1, routed.get());

    SnowflakeIdGenerator snowflake = new SnowflakeIdGenerator(29);
    OperationsInboundEventHandler handler = new OperationsInboundEventHandler(
        new JdbcInboxDeduplicator(snowflake), provider, router);
    try (Connection conn = ds.getConnection()) {
      conn.setAutoCommit(false);
      assertTrue(handler.handle(conn, 10L, "alop-operations.agreement", "evt-9", 1L,
          "agreement.agreement.signed.v1", "{}"));
      conn.commit();
    }
    try (Connection conn = ds.getConnection()) {
      conn.setAutoCommit(false);
      assertFalse(handler.handle(conn, 10L, "alop-operations.agreement", "evt-9", 1L,
          "agreement.agreement.signed.v1", "{}"));
      conn.commit();
    }
    assertEquals(2, routed.get());
  }

  @Test
  void internalControllerAndHttpClientExposeTenantScopedReads() throws Exception {
    JdbcDataSource ds = newDb();
    AtomicLong ids = new AtomicLong(2000L);
    MybatisOperationsRepository repo = new MybatisOperationsRepository(ds, ids::incrementAndGet);
    OperationsDomainService domain = new OperationsDomainService();
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    OperationsCommandHandler commands = new OperationsCommandHandler(
        domain, repo, repo, repo, repo, repo, repo, events -> {},
        ids::incrementAndGet, clock);
    OperationsQueryHandler queries = new OperationsQueryHandler(
        repo, repo, repo, repo, repo, repo, clock);
    OperationsInternalController controller = new OperationsInternalController(queries, commands);

    WorkOrderDto created = commands.createWorkOrder(new OperationsCommands.CreateWorkOrderCommand(
        10L, "WO-INT-1", WorkOrderType.REPAIR, 900L, 300L, null, null,
        WorkOrderPriority.MEDIUM, null, "internal test", 7L));
    var found = controller.getWorkOrder(10L, created.id(), "t1");
    assertEquals(HttpStatus.OK, found.getStatusCode());
    var notFound = controller.getWorkOrder(20L, created.id(), "t2");
    assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());
    var list = controller.listOpenWorkOrders(10L, "OPEN", "t3");
    assertEquals(HttpStatus.OK, list.getStatusCode());
    var handover = controller.getHandover(10L, 999L, "t4");
    assertEquals(HttpStatus.NOT_FOUND, handover.getStatusCode());

    OperationsClientAdapter adapter = new OperationsClientAdapter(queries);
    assertTrue(adapter.findWorkOrder(10L, created.id()).isPresent());
    assertTrue(adapter.findWorkOrder(20L, created.id()).isEmpty());
    assertEquals(1, adapter.listOpenWorkOrders(10L).size());

    // HTTP client parses internal envelope and returns empty on 404.
    HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
    String body = "{\"code\":\"0\",\"message\":\"success\",\"data\":{\"id\":"
        + created.id() + ",\"tenantId\":10,\"workOrderNo\":\"WO-INT-1\",\"workOrderType\":\"REPAIR\","
        + "\"priority\":\"MEDIUM\",\"status\":\"OPEN\",\"version\":0,"
        + "\"createdAt\":\"2026-12-20T00:00:00Z\",\"updatedAt\":\"2026-12-20T00:00:00Z\"}}";
    server.createContext("/internal/operations/v1/work-orders/" + created.id(), exchange -> {
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(200, bytes.length);
      exchange.getResponseBody().write(bytes);
      exchange.close();
    });
    server.createContext("/internal/operations/v1/work-orders", exchange -> {
      byte[] bytes = "{\"code\":\"0\",\"data\":[]}".getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(200, bytes.length);
      exchange.getResponseBody().write(bytes);
      exchange.close();
    });
    server.createContext("/internal/operations/v1/work-orders/998", exchange -> {
      exchange.sendResponseHeaders(403, -1);
      exchange.close();
    });
    server.createContext("/internal/operations/v1/work-orders/997", exchange -> {
      exchange.sendResponseHeaders(500, -1);
      exchange.close();
    });
    server.start();
    try {
      HttpOperationsClient client = new HttpOperationsClient(
          "http://localhost:" + server.getAddress().getPort());
      var dto = client.findWorkOrder(10L, created.id()).orElseThrow();
      assertEquals("WO-INT-1", dto.workOrderNo());
      assertNotNull(client.listOpenWorkOrders(10L));
      assertTrue(client.findWorkOrder(10L, 999L).isEmpty());

      // Rejected internal credentials must never masquerade as "not found".
      BusinessException auth = assertThrows(BusinessException.class,
          () -> client.findWorkOrder(10L, 998L));
      assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), auth.error().code());
      // Transport/server faults surface as an explicit dependency error.
      BusinessException dependency = assertThrows(BusinessException.class,
          () -> client.findWorkOrder(10L, 997L));
      assertEquals(CommonErrors.DEPENDENCY_UNAVAILABLE.code(), dependency.error().code());
    } finally {
      server.stop(0);
    }
  }
}
