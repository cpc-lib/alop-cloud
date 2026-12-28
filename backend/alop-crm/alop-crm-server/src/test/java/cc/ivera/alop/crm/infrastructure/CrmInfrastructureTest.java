package cc.ivera.alop.crm.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.crm.api.dto.CustomerDto;
import cc.ivera.alop.crm.api.enums.OpportunityStage;
import cc.ivera.alop.crm.application.command.CrmCommandHandler;
import cc.ivera.alop.crm.application.command.CrmCommands;
import cc.ivera.alop.crm.application.query.CrmQueryHandler;
import cc.ivera.alop.crm.domain.activity.CrmActivity;
import cc.ivera.alop.crm.domain.customer.Customer;
import cc.ivera.alop.crm.domain.event.CustomerCreatedEvent;
import cc.ivera.alop.crm.domain.lead.Lead;
import cc.ivera.alop.crm.domain.opportunity.Opportunity;
import cc.ivera.alop.crm.domain.quotation.Quotation;
import cc.ivera.alop.crm.domain.quotation.QuotationItem;
import cc.ivera.alop.crm.domain.service.CrmDomainService;
import cc.ivera.alop.crm.domain.task.CrmTask;
import cc.ivera.alop.crm.domain.viewing.Viewing;
import cc.ivera.alop.crm.infrastructure.client.HttpCrmClient;
import cc.ivera.alop.crm.infrastructure.integration.CrmClientAdapter;
import cc.ivera.alop.crm.infrastructure.integration.CrmEventEnvelopeSerializer;
import cc.ivera.alop.crm.infrastructure.integration.OutboxCrmEventPublisher;
import cc.ivera.alop.crm.infrastructure.mq.CrmEventRouter;
import cc.ivera.alop.crm.infrastructure.persistence.repository.MybatisCrmRepository;
import cc.ivera.alop.crm.interfaces.internal.CrmInternalController;
import cc.ivera.alop.crm.interfaces.mq.CrmInboundEventHandler;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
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

class CrmInfrastructureTest {

  private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");

  private static JdbcDataSource newDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:crm_infra_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE crm_lead (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, lead_no VARCHAR(64) NOT NULL, source VARCHAR(32) NOT NULL, name VARCHAR(128) NULL, phone_ciphertext VARCHAR(512) NULL, phone_hash VARCHAR(128) NULL, email VARCHAR(256) NULL, company VARCHAR(256) NULL, requirement VARCHAR(2048) NULL, owner_user_id BIGINT NULL, owner_team_id BIGINT NULL, status VARCHAR(32) NOT NULL, first_contact_due_at TIMESTAMP NULL, first_contact_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE customer (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, customer_no VARCHAR(64) NOT NULL, customer_type VARCHAR(32) NOT NULL, customer_name VARCHAR(256) NOT NULL, phone_ciphertext VARCHAR(512) NULL, phone_hash VARCHAR(128) NULL, email VARCHAR(256) NULL, company_name VARCHAR(256) NULL, source VARCHAR(32) NULL, customer_level VARCHAR(32) NULL, credit_level VARCHAR(32) NULL, owner_user_id BIGINT NULL, owner_team_id BIGINT NULL, status VARCHAR(32) NOT NULL, merged_to_customer_id BIGINT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, email_verified_at TIMESTAMP NULL, phone_verified_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE customer_ownership_history (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, old_owner_id BIGINT NULL, new_owner_id BIGINT NULL, reason VARCHAR(512) NULL, changed_by BIGINT NOT NULL, changed_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE customer_merge_record (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, source_customer_id BIGINT NOT NULL, target_customer_id BIGINT NOT NULL, merge_snapshot VARCHAR(4096) NOT NULL, merged_by BIGINT NOT NULL, merged_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE opportunity (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, opportunity_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_type VARCHAR(32) NOT NULL, budget_min DECIMAL(18,2) NULL, budget_max DECIMAL(18,2) NULL, required_area_min DECIMAL(12,2) NULL, required_area_max DECIMAL(12,2) NULL, expected_start TIMESTAMP NULL, expected_end TIMESTAMP NULL, preferred_region VARCHAR(256) NULL, owner_user_id BIGINT NULL, stage VARCHAR(32) NOT NULL, stage_enter_at TIMESTAMP NOT NULL, lost_reason_code VARCHAR(64) NULL, lost_reason VARCHAR(512) NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE opportunity_stage_history (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, opportunity_id BIGINT NOT NULL, from_stage VARCHAR(32) NULL, to_stage VARCHAR(32) NOT NULL, changed_by BIGINT NOT NULL, changed_at TIMESTAMP NOT NULL, duration_seconds BIGINT NULL, reason VARCHAR(512) NULL)");
      st.execute("CREATE TABLE viewing_appointment (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, viewing_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_id BIGINT NULL, appointment_time TIMESTAMP NOT NULL, advisor_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, arrived_at TIMESTAMP NULL, completed_at TIMESTAMP NULL, customer_feedback VARCHAR(2048) NULL, intention_level VARCHAR(32) NULL, advisor_comment VARCHAR(2048) NULL, next_follow_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE quotation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, quotation_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_id BIGINT NOT NULL, current_version_no INT NOT NULL DEFAULT 1, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE quotation_version (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, quotation_id BIGINT NOT NULL, version_no INT NOT NULL, currency CHAR(3) NOT NULL, valid_from TIMESTAMP NOT NULL, valid_until TIMESTAMP NOT NULL, subtotal_amount DECIMAL(18,2) NOT NULL, discount_amount DECIMAL(18,2) NOT NULL DEFAULT 0, total_amount DECIMAL(18,2) NOT NULL, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, billing_cycle_months INT NULL, status VARCHAR(32) NOT NULL, approval_instance_id VARCHAR(128) NULL, created_by BIGINT NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE quotation_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, quotation_version_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, offering_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, quantity DECIMAL(20,6) NOT NULL DEFAULT 1, unit_price DECIMAL(20,8) NOT NULL, guidance_price DECIMAL(18,2) NULL, floor_price DECIMAL(18,2) NULL, discount_amount DECIMAL(18,2) NOT NULL DEFAULT 0, final_amount DECIMAL(18,2) NOT NULL)");
      st.execute("CREATE TABLE crm_activity (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, opportunity_id BIGINT NULL, activity_type VARCHAR(32) NOT NULL, content VARCHAR(2048) NULL, operator_id BIGINT NOT NULL, occurred_at TIMESTAMP NOT NULL, next_follow_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE crm_task (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, task_no VARCHAR(64) NOT NULL, customer_id BIGINT NULL, opportunity_id BIGINT NULL, task_type VARCHAR(32) NOT NULL, title VARCHAR(256) NOT NULL, due_at TIMESTAMP NULL, owner_user_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload VARCHAR(4096) NOT NULL, status VARCHAR(16) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, published_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(16) NOT NULL, processed_at TIMESTAMP NULL, error_message VARCHAR(1024) NULL, CONSTRAINT uk_crm_inbox UNIQUE (tenant_id, consumer_group, event_id))");
    }
    return ds;
  }

  @Test
  void mybatisRepositoryPersistsAllAggregatesAndEnforcesCas() throws Exception {
    JdbcDataSource ds = newDb();
    AtomicLong ids = new AtomicLong(1000L);
    MybatisCrmRepository repo = new MybatisCrmRepository(ds, ids::incrementAndGet);

    Lead lead = Lead.create(1L, 10L, "L-001", "MINIAPP", "Alice", null, null, null, null,
        null, 42L, 7L, NOW);
    repo.save(lead);
    Lead loadedLead = repo.findLead(10L, 1L).orElseThrow();
    loadedLead.startContact(NOW);
    repo.save(loadedLead);
    assertEquals("CONTACTING", repo.findLead(10L, 1L).orElseThrow().status.name());
    assertTrue(repo.findLead(20L, 1L).isEmpty());
    assertTrue(repo.findByLeadNo(10L, "L-001").isPresent());
    assertEquals(1, repo.findLeadsByOwner(10L, 42L).size());

    Lead stale = Lead.rehydrate(1L, 10L, "L-001", "MINIAPP", "Alice", null, null, null, null,
        null, 42L, 7L, cc.ivera.alop.crm.api.enums.LeadStatus.CONTACTING,
        NOW.plus(Duration.ofHours(24)), NOW, 1, NOW, NOW);
    assertThrows(BusinessException.class, () -> repo.save(stale));

    Customer customer = Customer.create(2L, 10L, "C-001", "PERSONAL", "Alice", null, null,
        "a@x.com", null, "MINIAPP", 42L, 7L, NOW);
    repo.save(customer);
    Customer loadedCustomer = repo.findCustomer(10L, 2L).orElseThrow();
    Long old = loadedCustomer.changeOwner(43L, 8L, NOW);
    loadedCustomer.verifyEmail(NOW);
    repo.save(loadedCustomer);
    assertEquals(43L, repo.findCustomer(10L, 2L).orElseThrow().ownerUserId);
    assertNotNull(repo.findCustomer(10L, 2L).orElseThrow().emailVerifiedAt);
    repo.appendOwnershipHistory(new cc.ivera.alop.crm.domain.assignment.OwnershipHistory(
        3L, 10L, 2L, old, 43L, "rebalance", 7L, NOW));
    assertEquals(1, repo.findOwnershipHistory(10L, 2L).size());
    Customer target = Customer.create(4L, 10L, "C-002", "PERSONAL", "Bob", null, null,
        null, null, null, 44L, 8L, NOW);
    repo.save(target);
    loadedCustomer.mergeInto(4L, NOW);
    repo.save(loadedCustomer);
    assertEquals("MERGED", repo.findCustomer(10L, 2L).orElseThrow().status.name());
    repo.appendMergeRecord(new cc.ivera.alop.crm.domain.customer.CustomerMergeRecord(
        5L, 10L, 2L, 4L, "{}", 7L, NOW));
    assertEquals(1, repo.findMergeRecords(10L, 2L).size());

    Opportunity opp = Opportunity.create(6L, 10L, "OPP-001", 2L, "LEASE",
        new BigDecimal("3000"), new BigDecimal("5000"), NOW, NOW.plus(Duration.ofDays(365)),
        "CBD", 42L, NOW);
    repo.save(opp);
    Opportunity loadedOpp = repo.findOpportunity(10L, 6L).orElseThrow();
    loadedOpp.moveToNext(NOW);
    repo.save(loadedOpp);
    assertEquals("QUALIFIED", repo.findOpportunity(10L, 6L).orElseThrow().stage.name());
    repo.appendStageHistory(new cc.ivera.alop.crm.domain.opportunity.OpportunityStageHistory(
        7L, 10L, 6L, "NEW", "QUALIFIED", 7L, NOW, null, null));
    assertEquals(1, repo.findStageHistory(10L, 6L).size());
    assertEquals(1, repo.findOpportunitiesByCustomer(10L, 2L).size());

    Viewing viewing = Viewing.create(8L, 10L, "V-001", 2L, 6L,
        NOW.plus(Duration.ofDays(1)), 42L);
    repo.save(viewing);
    Viewing loadedViewing = repo.findViewing(10L, 8L).orElseThrow();
    loadedViewing.confirm();
    loadedViewing.arrive(NOW);
    loadedViewing.complete("nice", "HIGH", "good", null, NOW);
    repo.save(loadedViewing);
    assertEquals("COMPLETED", repo.findViewing(10L, 8L).orElseThrow().status.name());
    assertEquals(1, repo.findViewingsByCustomer(10L, 2L).size());

    QuotationItem item = QuotationItem.create(9L, 10L, 100L, 900L, 800L, NOW,
        NOW.plus(Duration.ofDays(30)), BigDecimal.ONE, new BigDecimal("1000"),
        new BigDecimal("1200"), new BigDecimal("900"), new BigDecimal("50"));
    Quotation quotation = new CrmDomainService().createQuotation(10L, 10L, "Q-001", 2L, 6L,
        100L, "CNY", NOW, NOW.plus(Duration.ofDays(7)), new BigDecimal("300"), 12, 42L,
        List.of(item), false, NOW);
    repo.save(quotation);
    Quotation loadedQuote = repo.findQuotation(10L, 10L).orElseThrow();
    assertEquals(1, loadedQuote.versions.size());
    assertEquals(1, loadedQuote.currentVersion().items.size());
    loadedQuote.submitForApproval(1);
    loadedQuote.approve(1, "APP-1");
    loadedQuote.send(1, NOW);
    repo.save(loadedQuote);
    Quotation persistedQuote = repo.findQuotation(10L, 10L).orElseThrow();
    assertEquals("SENT", persistedQuote.status.name());
    assertEquals("SENT", persistedQuote.currentVersion().status.name());
    assertEquals("APP-1", persistedQuote.currentVersion().approvalInstanceId);
    assertEquals(1, repo.findQuotationsByCustomer(10L, 2L).size());
    assertEquals(1, repo.findQuotationsByOpportunity(10L, 6L).size());

    repo.append(CrmActivity.record(11L, 10L, 2L, 6L, "CALL", "hi", 42L, null, NOW));
    assertEquals(1, repo.findByCustomer(10L, 2L).size());
    CrmTask task = CrmTask.create(12L, 10L, "T-001", 2L, 6L, "CALL", "call",
        NOW.plus(Duration.ofDays(1)), 42L);
    repo.save(task);
    CrmTask loadedTask = repo.findTask(10L, 12L).orElseThrow();
    loadedTask.complete();
    repo.save(loadedTask);
    assertEquals("DONE", repo.findTask(10L, 12L).orElseThrow().status);
    assertTrue(repo.findOpenTasksByOwner(10L, 42L).isEmpty());
  }

  @Test
  void eventEnvelopeOutboxRouterAndInboxWork() throws Exception {
    CustomerCreatedEvent event = new CustomerCreatedEvent(1L, 10L, "C-001", "PERSONAL",
        "Alice", NOW);
    String json = CrmEventEnvelopeSerializer.serialize("evt-1", "trace-1", event);
    assertTrue(json.contains("\"eventType\":\"crm.customer.created.v1\""));
    assertTrue(json.contains("\"aggregateType\":\"Customer\""));
    assertTrue(json.contains("\"customerNo\":\"C-001\""));

    JdbcDataSource ds = newDb();
    var factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    var provider = (InternalEventContext.Provider) factory.invoke(null, "alop-crm");
    AtomicLong ids = new AtomicLong(5000L);
    OutboxCrmEventPublisher publisher = new OutboxCrmEventPublisher(
        ds, new JdbcOutboxStore(), provider, ids::incrementAndGet);
    publisher.publish(List.of(event));
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(1), MAX(event_type) FROM mq_outbox")) {
      rs.next();
      assertEquals(1, rs.getInt(1));
      assertEquals("crm.customer.created.v1", rs.getString(2));
    }

    AtomicInteger routed = new AtomicInteger();
    CrmEventRouter router = new CrmEventRouter()
        .register("agreement.agreement.signed.v1", payload -> routed.incrementAndGet());
    assertTrue(router.route("agreement.agreement.signed.v1", "{}"));
    assertFalse(router.route("unknown.event", "{}"));
    SnowflakeIdGenerator snowflake = new SnowflakeIdGenerator(19);
    CrmInboundEventHandler handler = new CrmInboundEventHandler(
        new JdbcInboxDeduplicator(snowflake), provider, router);
    try (Connection conn = ds.getConnection()) {
      conn.setAutoCommit(false);
      assertTrue(handler.handle(conn, 10L, "alop-crm.agreement", "evt-9", 1L,
          "agreement.agreement.signed.v1", "{}"));
      conn.commit();
    }
    try (Connection conn = ds.getConnection()) {
      conn.setAutoCommit(false);
      assertFalse(handler.handle(conn, 10L, "alop-crm.agreement", "evt-9", 1L,
          "agreement.agreement.signed.v1", "{}"));
      conn.commit();
    }
    assertEquals(2, routed.get());
  }

  @Test
  void internalControllerAndHttpClientExposeTenantScopedReads() throws Exception {
    JdbcDataSource ds = newDb();
    AtomicLong ids = new AtomicLong(2000L);
    MybatisCrmRepository repo = new MybatisCrmRepository(ds, ids::incrementAndGet);
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    CrmCommandHandler commands = new CrmCommandHandler(
        new CrmDomainService(), repo, repo, repo, repo, repo, repo, repo, events -> {},
        ids::incrementAndGet, clock);
    CrmQueryHandler queries = new CrmQueryHandler(repo, repo, repo, repo, repo);
    CrmInternalController controller = new CrmInternalController(queries);

    CustomerDto created = commands.createCustomer(new CrmCommands.CreateCustomerCommand(
        10L, "C-INT-1", "PERSONAL", "Alice", null, null, "a@x.com", null, "MINIAPP", 42L, 7L));
    assertEquals(HttpStatus.OK, controller.getCustomer(10L, created.id(), "t1").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.getCustomer(20L, created.id(), "t2").getStatusCode());
    var c360 = controller.getCustomer360(10L, created.id(), "t3");
    assertEquals(HttpStatus.OK, c360.getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.getQuotation(10L, 999L, "t4").getStatusCode());

    CrmClientAdapter adapter = new CrmClientAdapter(queries);
    assertTrue(adapter.findCustomer(10L, created.id()).isPresent());
    assertTrue(adapter.findCustomer(20L, created.id()).isEmpty());
    assertEquals(created.id(), adapter.getCustomer360(10L, created.id()).customer().id());

    HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
    String body = "{\"code\":\"0\",\"message\":\"success\",\"data\":{\"id\":" + created.id()
        + ",\"tenantId\":10,\"customerNo\":\"C-INT-1\",\"customerType\":\"PERSONAL\","
        + "\"customerName\":\"Alice\",\"email\":\"a@x.com\",\"status\":\"ACTIVE\",\"version\":0}}";
    server.createContext("/internal/crm/v1/customers/" + created.id(), exchange -> {
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(200, bytes.length);
      exchange.getResponseBody().write(bytes);
      exchange.close();
    });
    server.createContext("/internal/crm/v1/customers/998", exchange -> {
      exchange.sendResponseHeaders(403, -1);
      exchange.close();
    });
    server.createContext("/internal/crm/v1/customers/997", exchange -> {
      exchange.sendResponseHeaders(500, -1);
      exchange.close();
    });
    server.start();
    try {
      HttpCrmClient client = new HttpCrmClient("http://localhost:" + server.getAddress().getPort());
      var dto = client.findCustomer(10L, created.id()).orElseThrow();
      assertEquals("C-INT-1", dto.customerNo());
      assertTrue(client.findCustomer(10L, 999L).isEmpty());

      BusinessException auth = assertThrows(BusinessException.class,
          () -> client.findCustomer(10L, 998L));
      assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), auth.error().code());
      BusinessException dependency = assertThrows(BusinessException.class,
          () -> client.findCustomer(10L, 997L));
      assertEquals(CommonErrors.DEPENDENCY_UNAVAILABLE.code(), dependency.error().code());
    } finally {
      server.stop(0);
    }
  }
}
