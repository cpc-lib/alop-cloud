package cc.ivera.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.finance.infrastructure.persistence.mapper.ReconciliationCenterMapper;
import cc.ivera.alop.finance.interfaces.rest.ReconciliationV1Controller;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class SagaDiscrepancyReconciliationTest {

  private static JdbcDataSource createDataSource() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:recon_saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         InputStream ddlIn = SagaDiscrepancyReconciliationTest.class
             .getResourceAsStream("/db/extensions/V101__durable_saga_tables.sql")) {
      for (String raw : new String(ddlIn.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
      st.execute("CREATE TABLE refund_amount_reservation ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_no VARCHAR(64) NOT NULL, "
          + "refund_request_id VARCHAR(128) NOT NULL, payment_order_id BIGINT NOT NULL, "
          + "original_payment_transaction_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, "
          + "currency CHAR(3) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, "
          + "reserved_amount DECIMAL(18,2) NOT NULL, confirmed_amount DECIMAL(18,2) NOT NULL DEFAULT 0, "
          + "status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, "
          + "created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE reconciliation_exception ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, exception_no VARCHAR(64) NOT NULL, "
          + "exception_type VARCHAR(64) NOT NULL, severity VARCHAR(16) NOT NULL, "
          + "business_type VARCHAR(32) NULL, business_id BIGINT NULL, "
          + "channel_payload VARCHAR(2048) NULL, local_payload VARCHAR(2048) NULL, "
          + "status VARCHAR(32) NOT NULL, owner_user_id BIGINT NULL, "
          + "resolution_type VARCHAR(64) NULL, resolution_reason VARCHAR(1024) NULL, "
          + "resolved_by BIGINT NULL, resolved_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE receivable ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, "
          + "status VARCHAR(32) NOT NULL, outstanding_amount DECIMAL(18,2) NOT NULL)");
    }
    return ds;
  }

  @Test
  void reportsSagaDiscrepanciesCrossChecksRefundReservationsAndRecordsIdempotentExceptions() throws Exception {
    JdbcDataSource ds = createDataSource();
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      // Tenant 100: 1 COMPLETED, 1 MANUAL_INTERVENTION (UNKNOWN step), 1 RUNNING lease-expired, 1 RETRY_WAIT overdue
      st.execute("INSERT INTO saga_instance VALUES (1, 100, 'finance.refund.reconcile', 'REF-OK', 'COMPLETED', '{}', 0, NULL, NULL, NULL, NULL, 1, '2026-12-28 08:00:00', '2026-12-28 08:01:00')");
      st.execute("INSERT INTO saga_instance VALUES (2, 100, 'finance.refund.reconcile', 'REF-PARKED', 'MANUAL_INTERVENTION', '{}', 1, 'Payment outcome UNKNOWN', NULL, NULL, NULL, 1, '2026-12-28 08:30:00', '2026-12-28 08:31:00')");
      st.execute("INSERT INTO saga_step VALUES (21, 100, 2, 'query_payment_refund', 1, 'UNKNOWN', 1, 'gateway timeout', '2026-12-28 08:31:00')");
      st.execute("INSERT INTO saga_instance VALUES (3, 100, 'finance.refund.reconcile', 'REF-STALLED', 'RUNNING', '{}', 0, NULL, NULL, 'worker-crashed', '2026-12-28 09:40:00', 1, '2026-12-28 09:30:00', '2026-12-28 09:30:00')");
      st.execute("INSERT INTO saga_instance VALUES (4, 100, 'finance.refund.reconcile', 'REF-RETRY', 'RETRY_WAIT', '{}', 2, '503 unavailable', '2026-12-28 09:50:00', NULL, NULL, 1, '2026-12-28 09:20:00', '2026-12-28 09:25:00')");
      // Tenant 200 (must stay isolated from Tenant 100)
      st.execute("INSERT INTO saga_instance VALUES (9, 200, 'finance.refund.reconcile', 'REF-OTHER', 'MANUAL_INTERVENTION', '{}', 3, 'other tenant err', NULL, NULL, NULL, 1, '2026-12-28 08:00:00', '2026-12-28 08:00:00')");

      // Refund reservations for Tenant 100:
      // 1) Stale RESERVED with MANUAL_INTERVENTION saga
      st.execute("INSERT INTO refund_amount_reservation VALUES (501, 100, 'RES-501', 'REF-PARKED', 11, 12, 300, 'CNY', 500.00, 500.00, 0.00, 'RESERVED', NULL, 0, '2026-12-28 08:30:00', '2026-12-28 08:30:00')");
      // 2) Stale RESERVED with NO saga at all
      st.execute("INSERT INTO refund_amount_reservation VALUES (502, 100, 'RES-502', 'REF-NO-SAGA', 13, 14, 300, 'CNY', 250.00, 250.00, 0.00, 'RESERVED', NULL, 0, '2026-12-28 09:00:00', '2026-12-28 09:00:00')");
      // 3) Fresh RESERVED (5 minutes old, below 15m stale threshold -> ignored)
      st.execute("INSERT INTO refund_amount_reservation VALUES (503, 100, 'RES-503', 'REF-FRESH', 15, 16, 300, 'CNY', 100.00, 100.00, 0.00, 'RESERVED', NULL, 0, '2026-12-28 09:55:00', '2026-12-28 09:55:00')");
      // 4) Tenant 200 stale reservation (must not leak into Tenant 100)
      st.execute("INSERT INTO refund_amount_reservation VALUES (599, 200, 'RES-599', 'REF-OTHER', 19, 20, 400, 'CNY', 999.00, 999.00, 0.00, 'RESERVED', NULL, 0, '2026-12-28 08:00:00', '2026-12-28 08:00:00')");
    }

    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(ReconciliationCenterMapper.class), List.of("mapper/ReconciliationCenterMapper.xml"));
    Clock clock = Clock.fixed(Instant.parse("2026-12-28T10:00:00Z"), ZoneOffset.UTC);
    ReconciliationCenterService service = new ReconciliationCenterService(
        factory, new AtomicLong(7000L)::incrementAndGet, clock);
    ReconciliationV1Controller controller = new ReconciliationV1Controller(service);

    TenantContext tenant100 = new TenantContext(100L, 1L, 1001L);
    TenantContext tenant200 = new TenantContext(200L, 2L, 2001L);

    // 1. Read-only GET endpoint returns Saga discrepancies + stale refund cross-check with tenant isolation
    var getResp = controller.getSagaDiscrepancies(tenant100, 15, 50, "trace-saga-1");
    assertEquals(200, getResp.getStatusCode().value());
    ReconciliationCenterService.SagaDiscrepancyReport report = getResp.getBody().data();
    assertNotNull(report);
    assertFalse(report.healthy());
    assertEquals(1L, report.manualInterventionCount());
    assertEquals(1L, report.retryWaitCount());
    assertEquals(1L, report.leaseExpiredCount());
    assertEquals(1L, report.unknownStepCount());
    assertEquals(2L, report.unreconciledRefundReservationCount());
    assertEquals(3, report.sagaDiscrepancies().size());
    assertEquals("MANUAL_INTERVENTION", report.sagaDiscrepancies().get(0).discrepancyKind());
    assertEquals("query_payment_refund", report.sagaDiscrepancies().get(0).failedStepName());
    assertEquals("UNKNOWN", report.sagaDiscrepancies().get(0).failedStepStatus());
    assertEquals("REFUND_RESERVATION_SAGA_PARKED", report.unreconciledRefundReservations().get(0).discrepancyKind());
    assertEquals("REFUND_RESERVATION_MISSING_SAGA", report.unreconciledRefundReservations().get(1).discrepancyKind());
    assertTrue(report.recordedExceptionNos().isEmpty());

    // Tenant 200 only sees its own discrepancies
    var t200Report = controller.getSagaDiscrepancies(tenant200, 15, 50, "trace-saga-2").getBody().data();
    assertEquals(1L, t200Report.manualInterventionCount());
    assertEquals(1L, t200Report.unreconciledRefundReservationCount());

    // 2. POST check persists idempotent CRITICAL/HIGH reconciliation_exceptions and blocks agreement close
    var checkResp = controller.checkSagaDiscrepancies(
        tenant100, new ReconciliationV1Controller.SagaDiscrepancyCheckReq(15, 50), "trace-saga-3");
    assertEquals(200, checkResp.getStatusCode().value());
    var checkReport = checkResp.getBody().data();
    // 2 saga exceptions (MANUAL_INTERVENTION + LEASE_EXPIRED_STALLED) + 2 refund reservation exceptions
    assertEquals(4, checkReport.recordedExceptionNos().size());

    // Re-running check is idempotent (no duplicate reconciliation_exception rows)
    service.reconcileSagaDiscrepancies(100L, 15, 50);
    List<ReconciliationCenterService.ReconciliationExceptionView> exceptions =
        service.listExceptions(100L, "OPEN", null, null, 50);
    assertEquals(4, exceptions.size());

    // CRITICAL saga discrepancy automatically blocks agreement close readiness
    var readiness = service.checkAgreementCloseReadiness(100L, 888L);
    assertFalse(readiness.ready());
    assertTrue(readiness.blockers().contains("OPEN_CRITICAL_RECONCILIATION_EXCEPTIONS"));
  }
}
