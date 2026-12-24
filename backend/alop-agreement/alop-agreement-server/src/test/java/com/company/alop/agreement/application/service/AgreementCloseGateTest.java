package com.company.alop.agreement.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.infrastructure.client.HttpFinanceCloseReadinessAdapter;
import com.company.alop.framework.common.error.BusinessException;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class AgreementCloseGateTest {

  @Test
  void closeFailsClosedWhenFinanceReportsBlockersOrIsUnconfigured() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:ag_gate_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE agreement ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_no VARCHAR(64) NOT NULL, "
          + "agreement_type VARCHAR(32) NOT NULL, customer_id BIGINT NOT NULL, "
          + "start_time TIMESTAMP NULL, end_time TIMESTAMP NULL, total_amount DECIMAL(18,2) NOT NULL, "
          + "deposit_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, "
          + "version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NULL, updated_at TIMESTAMP NULL)");
      st.execute("INSERT INTO agreement (id, tenant_id, agreement_no, agreement_type, customer_id, total_amount, deposit_amount, status, version) "
          + "VALUES (700, 100, 'AG-700', 'LEASE', 300, 12000.00, 3000.00, 'TERMINATING', 0)");
    }

    AgreementLifecycleService svc = new AgreementLifecycleService(
        ds, new AtomicLong(1000L)::incrementAndGet, Clock.systemUTC());

    // 1. Unconfigured HTTP adapter fails closed with 503
    svc.setFinanceCloseReadinessPort(new HttpFinanceCloseReadinessAdapter("", ""));
    BusinessException unconf = assertThrows(BusinessException.class, () -> svc.close(100L, 700L, 0));
    assertEquals(503, unconf.error().httpStatus());

    // 2. Finance blocker (CRITICAL reconciliation exception) blocks CLOSED with 409
    svc.setFinanceCloseReadinessPort((tenantId, agreementId) ->
        new FinanceCloseReadinessPort.CloseReadinessResult(false, List.of("OPEN_CRITICAL_RECONCILIATION_EXCEPTIONS")));
    BusinessException blocked = assertThrows(BusinessException.class, () -> svc.close(100L, 700L, 0));
    assertEquals(409, blocked.error().httpStatus());
    assertTrue(blocked.getMessage().contains("OPEN_CRITICAL_RECONCILIATION_EXCEPTIONS"));

    // 3. Finance ready=true allows transition to CLOSED
    svc.setFinanceCloseReadinessPort((tenantId, agreementId) ->
        FinanceCloseReadinessPort.CloseReadinessResult.readyResult());
    svc.close(100L, 700L, 0);
  }
}
