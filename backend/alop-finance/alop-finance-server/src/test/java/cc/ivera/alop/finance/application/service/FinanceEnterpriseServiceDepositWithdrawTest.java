package cc.ivera.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.finance.infrastructure.integration.HttpFinancePaymentWithdrawAdapter;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class FinanceEnterpriseServiceDepositWithdrawTest {

  private static JdbcDataSource createSchema() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:finwd_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE security_deposit_account (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, required_amount DECIMAL(18,2) NOT NULL, received_amount DECIMAL(18,2) NOT NULL DEFAULT 0, deducted_amount DECIMAL(18,2) NOT NULL DEFAULT 0, refunded_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, available_balance DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE security_deposit_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, deposit_account_id BIGINT NOT NULL, transaction_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, occurred_at TIMESTAMP NOT NULL, reason VARCHAR(512) NULL, idempotency_key VARCHAR(128) NULL, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot JSON NULL, after_snapshot JSON NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO security_deposit_account VALUES (986003, 100, 988003, 501, 'CNY', 15000.00, 15000.00, 0.00, 0.00, 0.00, 15000.00, 'PAID', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO security_deposit_account VALUES (986004, 100, 988004, 501, 'CNY', 10000.00, 10000.00, 10000.00, 0.00, 0.00, 0.00, 'CLOSED', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }
    return ds;
  }

  @Test
  void bridgesSettledDepositRefundToPaymentWithdrawWithAuditAndValidation() throws Exception {
    JdbcDataSource ds = createSchema();
    AtomicLong ids = new AtomicLong(500L);
    FinanceEnterpriseService service = new FinanceEnterpriseService(
        ds, ids::incrementAndGet, Clock.systemUTC(), null, null, new JdbcAuditLogWriter(ids::incrementAndGet));

    // Unconfigured port fails closed with 503
    BusinessException noPort = assertThrows(BusinessException.class, () ->
        service.createDepositWithdrawOrder(100L, 988003L, null, "BANK_FALLBACK",
            "张三", "6222021234567890", "招商银行", null, "退押金", 1001L));
    assertEquals(503, noPort.error().httpStatus());

    // Capture bridged request
    AtomicReference<FinancePaymentWithdrawPort.CreateDepositWithdrawReq> captured = new AtomicReference<>();
    service.setPaymentWithdrawPort(req -> {
      captured.set(req);
      return new FinancePaymentWithdrawPort.CreateDepositWithdrawRes(req.withdrawNo(), "PENDING_REVIEW", null);
    });

    // Settle with ¥500 deduction and ¥14,500 refunded
    FinanceEnterpriseService.SecurityDepositAccountView settled = service.settleSecurityDeposit(
        100L, 988003L, 0,
        List.of(new FinanceEnterpriseService.DepositDeductionItemCmd(9001L, new BigDecimal("500.00"))),
        true, "退租验收结算", 1001L);
    assertEquals("REFUNDED", settled.status());
    assertEquals(new BigDecimal("14500.00"), settled.refundedAmount());

    // Reject amount exceeding refunded amount
    BusinessException overAmt = assertThrows(BusinessException.class, () ->
        service.createDepositWithdrawOrder(100L, 988003L, new BigDecimal("14600.00"),
            "BANK_FALLBACK", "张三", "6222021234567890", "招商银行", null, "超额退押金", 1001L));
    assertEquals("INSUFFICIENT_DEPOSIT_BALANCE", overAmt.error().code());

    // Reject closed zero-refundable account
    BusinessException zeroBal = assertThrows(BusinessException.class, () ->
        service.createDepositWithdrawOrder(100L, 988004L, null,
            "BANK_FALLBACK", "张三", "6222021234567890", "招商银行", null, "零余额", 1001L));
    assertEquals("DEPOSIT_REFUND_AMOUNT_ZERO", zeroBal.error().code());

    // Reject missing payee account on BANK_FALLBACK
    assertThrows(IllegalArgumentException.class, () ->
        service.createDepositWithdrawOrder(100L, 988003L, null,
            "BANK_FALLBACK", "张三", "", "招商银行", null, "缺少卡号", 1001L));

    // Create deterministic idempotent DEPOSIT_REFUND withdraw_order
    FinanceEnterpriseService.DepositWithdrawOrderResult res = service.createDepositWithdrawOrder(
        100L, 988003L, null, "BANK_FALLBACK", "张三", "6222021234567890",
        "招商银行", "tenant-100-bank", "退租押金出款", 1001L);
    assertEquals("WD-DEP-988003-V1", res.withdrawNo());
    assertEquals(new BigDecimal("14500.00"), res.amount());
    assertEquals("PENDING_REVIEW", res.status());
    assertEquals(986003L, captured.get().sourceId());
    assertEquals("tenant-100-bank", captured.get().credentialRef());

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT COUNT(1) FROM audit_log WHERE tenant_id = 100 AND action = 'DEPOSIT_WITHDRAW_CREATED'")) {
      assertTrue(rs.next());
      assertEquals(1, rs.getInt(1));
    }
  }

  @Test
  void httpAdapterFailsClosedWhenUnconfigured() {
    HttpFinancePaymentWithdrawAdapter adapter = new HttpFinancePaymentWithdrawAdapter("", "");
    BusinessException ex = assertThrows(BusinessException.class, () ->
        adapter.createWithdrawOrder(new FinancePaymentWithdrawPort.CreateDepositWithdrawReq(
            100L, 1001L, "WD-DEP-1-V0", 1L, "BANK_FALLBACK", "TENANT_DIRECT",
            "tenant-100-default", new BigDecimal("100.00"), "CNY",
            "张三", "622200", "招行", null)));
    assertEquals(503, ex.error().httpStatus());
    assertEquals("PAYMENT_WITHDRAW_BRIDGE_NOT_CONFIGURED", ex.error().code());
  }
}
