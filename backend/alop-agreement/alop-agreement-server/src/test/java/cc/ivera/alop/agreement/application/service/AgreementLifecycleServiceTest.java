package cc.ivera.alop.agreement.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class AgreementLifecycleServiceTest {

  @Test
  void executesOptimisticCasAgreementLifecycle() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:ag_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE agreement (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_no VARCHAR(64) NOT NULL, agreement_type VARCHAR(32) NOT NULL, customer_id BIGINT NOT NULL, source_quotation_version_id BIGINT NOT NULL, source_reservation_id BIGINT NOT NULL, previous_agreement_id BIGINT NULL, sign_time TIMESTAMP NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, currency CHAR(3) NOT NULL, total_amount DECIMAL(18,2) NOT NULL, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, expiry_stage VARCHAR(16) NOT NULL DEFAULT 'NONE', version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE agreement_sign_process (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, reservation_id BIGINT NOT NULL, process_status VARCHAR(32) NOT NULL, asset_commit_status VARCHAR(32) NOT NULL, agreement_commit_status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, request_id VARCHAR(128) NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }

    AgreementLifecycleService service = new AgreementLifecycleService(
        ds, new AtomicLong(1000L)::incrementAndGet, Clock.systemUTC());
    AgreementLifecycleService.AgreementRecord ag = service.createDraft(
        10L, "AG-001", "LEASE", 501L, 601L, 701L,
        Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2027-12-20T00:00:00Z"),
        "CNY", new BigDecimal("120000.00"), new BigDecimal("20000.00"));
    assertEquals("DRAFT", ag.status());

    // Stale version fails
    assertThrows(BusinessException.class, () -> service.submit(10L, ag.id(), 99));
    service.submit(10L, ag.id(), 0);
    service.sign(10L, ag.id(), 1, "req-sign-001");
    assertEquals("SIGNED", service.findAgreement(10L, ag.id()).orElseThrow().status());

    service.requestTermination(10L, ag.id(), 2);
    service.close(10L, ag.id(), 3);
    assertEquals("CLOSED", service.findAgreement(10L, ag.id()).orElseThrow().status());

    // Outbox enqueue path: signing emits agreement.agreement.signed.v1 with required agreement_item fields.
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE agreement_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, offering_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, unit_price DECIMAL(20,8) NOT NULL, quantity DECIMAL(20,6) NOT NULL DEFAULT 1, discount_amount DECIMAL(18,2) NOT NULL DEFAULT 0, amount DECIMAL(18,2) NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload VARCHAR(4096) NOT NULL, status VARCHAR(16) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, published_at TIMESTAMP NULL)");
    }
    var factory = cc.ivera.alop.framework.common.messaging.InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    var provider = (cc.ivera.alop.framework.common.messaging.InternalEventContext.Provider) factory.invoke(null, "alop-agreement");
    AgreementLifecycleService outboxSvc = new AgreementLifecycleService(
        ds, new AtomicLong(2000L)::incrementAndGet, Clock.systemUTC(),
        new cc.ivera.alop.framework.outbox.JdbcOutboxStore(), provider);
    AgreementLifecycleService.AgreementRecord ag2 = outboxSvc.createDraft(
        10L, "AG-002", "LEASE", 502L, 602L, 702L,
        Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2027-12-20T00:00:00Z"),
        "CNY", new BigDecimal("60000.00"), new BigDecimal("10000.00"));
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO agreement_item VALUES (3001, 10, " + ag2.id()
          + ", 101, 701, TIMESTAMP '2026-12-20 00:00:00', TIMESTAMP '2027-12-20 00:00:00', 5000, 12, 0, 60000, TIMESTAMP '2026-12-20 00:00:00', NULL, 'ACTIVE')");
    }
    outboxSvc.submit(10L, ag2.id(), 0);
    outboxSvc.sign(10L, ag2.id(), 1, "req-sign-002");
    outboxSvc.requestTermination(10L, ag2.id(), 2);
    outboxSvc.close(10L, ag2.id(), 3, "NORMAL_EXPIRY");

    // Verify EFFECTIVE agreement can transition directly to TERMINATING per SPEC state machine
    AgreementLifecycleService.AgreementRecord agEff = outboxSvc.createDraft(
        10L, "AG-003", "LEASE", 503L, 603L, 703L,
        Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-12-31T00:00:00Z"),
        "CNY", new BigDecimal("80000.00"), new BigDecimal("15000.00"));
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("UPDATE agreement SET status = 'EFFECTIVE', version = 1 WHERE id = " + agEff.id());
    }
    outboxSvc.requestTermination(10L, agEff.id(), 1);
    assertEquals("TERMINATING", outboxSvc.findAgreement(10L, agEff.id()).orElseThrow().status());
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery(
             "SELECT event_type, payload FROM mq_outbox WHERE tenant_id = 10 ORDER BY id ASC")) {
      assertEquals(true, rs.next());
      assertEquals("agreement.agreement.signed.v1", rs.getString(1));
      String payload = rs.getString(2);
      assertEquals(true, payload.contains("\"agreementNo\":\"AG-002\""));
      assertEquals(true, payload.contains("\"resourceUnitId\":101"));

      assertEquals(true, rs.next());
      assertEquals("agreement.agreement.closed.v1", rs.getString(1));
      String closedPayload = rs.getString(2);
      assertEquals(true, closedPayload.contains("\"agreementNo\":\"AG-002\""));
      assertEquals(true, closedPayload.contains("\"closureReason\":\"NORMAL_EXPIRY\""));
      assertEquals(true, closedPayload.contains("\"settlementCompleted\":true"));
    }
  }
}
