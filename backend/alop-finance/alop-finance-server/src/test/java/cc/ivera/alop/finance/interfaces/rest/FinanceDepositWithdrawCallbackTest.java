package cc.ivera.alop.finance.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.finance.application.service.FinanceAllocationService;
import cc.ivera.alop.finance.application.service.FinanceEnterpriseService;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class FinanceDepositWithdrawCallbackTest {

  @Test
  void enforcesInternalTokenAndHandlesSucceededFailedAndReplayIdempotently() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:finwcb_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE security_deposit_account (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, required_amount DECIMAL(18,2) NOT NULL, received_amount DECIMAL(18,2) NOT NULL DEFAULT 0, deducted_amount DECIMAL(18,2) NOT NULL DEFAULT 0, refunded_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, available_balance DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE security_deposit_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, deposit_account_id BIGINT NOT NULL, transaction_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, occurred_at TIMESTAMP NOT NULL, reason VARCHAR(512) NULL, idempotency_key VARCHAR(128) NULL, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot JSON NULL, after_snapshot JSON NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
      // Already settled deposit (refunded=14749, available=0, status=REFUNDED)
      st.execute("INSERT INTO security_deposit_account VALUES (986003, 100, 988003, 1001, 'CNY', 15000.00, 15000.00, 251.00, 14749.00, 0.00, 0.00, 'REFUNDED', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      // Second account for FAILED callback
      st.execute("INSERT INTO security_deposit_account VALUES (986005, 100, 988005, 1001, 'CNY', 10000.00, 10000.00, 0.00, 10000.00, 0.00, 0.00, 'REFUNDED', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }

    AtomicLong ids = new AtomicLong(2000L);
    FinanceAllocationService alloc = new FinanceAllocationService(ds, ids::incrementAndGet, Clock.systemUTC());
    FinanceEnterpriseService ent = new FinanceEnterpriseService(
        ds, ids::incrementAndGet, Clock.systemUTC(), null, null, new JdbcAuditLogWriter(ids::incrementAndGet));

    // Unconfigured token fails closed 503
    FinanceInternalController uncfg = new FinanceInternalController(alloc, ent, "");
    var reqOk = new FinanceInternalController.DepositWithdrawStatusReq(
        100L, 5001L, "WD-DEP-988003-V1", 986003L, "SUCCEEDED",
        new BigDecimal("14749.00"), "CNY", "BILL-001", null, 1002L);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, uncfg.syncDepositWithdrawStatus("any", reqOk, "t0").getStatusCode());

    // Wrong token fails closed 403
    FinanceInternalController ctrl = new FinanceInternalController(alloc, ent, "secret-token");
    assertEquals(HttpStatus.FORBIDDEN, ctrl.syncDepositWithdrawStatus("bad-token", reqOk, "t1").getStatusCode());

    // SUCCEEDED transitions REFUNDED -> CLOSED and logs REFUND_CONFIRMED + audit_log
    var r1 = ctrl.syncDepositWithdrawStatus("secret-token", reqOk, "t2");
    assertEquals(HttpStatus.OK, r1.getStatusCode());
    assertEquals("CLOSED", r1.getBody().data().depositStatus());
    assertEquals("REFUND_CONFIRMED", r1.getBody().data().recordedTxType());
    assertFalse(r1.getBody().data().idempotentReplay());

    // Idempotent replay does not insert duplicate tx
    var r2 = ctrl.syncDepositWithdrawStatus("secret-token", reqOk, "t3");
    assertEquals(HttpStatus.OK, r2.getStatusCode());
    assertTrue(r2.getBody().data().idempotentReplay());

    // FAILED transitions to REFUND_FAILED
    var reqFail = new FinanceInternalController.DepositWithdrawStatusReq(
        100L, 5002L, "WD-DEP-988005-V1", 986005L, "FAILED",
        new BigDecimal("10000.00"), "CNY", null, "开户行信息不匹配", 1002L);
    var r3 = ctrl.syncDepositWithdrawStatus("secret-token", reqFail, "t4");
    assertEquals(HttpStatus.OK, r3.getStatusCode());
    assertEquals("REFUND_FAILED", r3.getBody().data().depositStatus());

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT COUNT(1) FROM security_deposit_transaction WHERE idempotency_key = 'WD-CB-WD-DEP-988003-V1-SUCCEEDED'")) {
      assertTrue(rs.next());
      assertEquals(1, rs.getInt(1));
    }
  }
}
