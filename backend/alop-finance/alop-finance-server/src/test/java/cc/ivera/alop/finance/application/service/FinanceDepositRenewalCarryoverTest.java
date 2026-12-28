package cc.ivera.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class FinanceDepositRenewalCarryoverTest {

  private static JdbcDataSource initDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:dep_carry_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("""
          CREATE TABLE security_deposit_account (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            agreement_id BIGINT NOT NULL,
            customer_id BIGINT NOT NULL,
            currency CHAR(3) NOT NULL,
            required_amount DECIMAL(18,2) NOT NULL,
            received_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
            deducted_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
            refunded_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
            reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
            available_balance DECIMAL(18,2) NOT NULL DEFAULT 0,
            status VARCHAR(32) NOT NULL,
            version INT NOT NULL DEFAULT 0,
            created_at TIMESTAMP NOT NULL,
            updated_at TIMESTAMP NOT NULL,
            UNIQUE (tenant_id, agreement_id)
          )
          """);
      st.execute("""
          CREATE TABLE security_deposit_transaction (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            deposit_account_id BIGINT NOT NULL,
            transaction_type VARCHAR(32) NOT NULL,
            source_type VARCHAR(32) NOT NULL,
            source_id BIGINT,
            amount DECIMAL(18,2) NOT NULL,
            currency CHAR(3) NOT NULL,
            occurred_at TIMESTAMP NOT NULL,
            reason VARCHAR(512),
            idempotency_key VARCHAR(128),
            created_by BIGINT,
            created_at TIMESTAMP NOT NULL,
            UNIQUE (tenant_id, deposit_account_id, idempotency_key)
          )
          """);
      st.execute("""
          CREATE TABLE receivable (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            receivable_no VARCHAR(64) NOT NULL,
            customer_id BIGINT NOT NULL,
            agreement_id BIGINT NOT NULL,
            bill_id BIGINT NOT NULL,
            charge_type VARCHAR(32) NOT NULL,
            due_date DATE NOT NULL,
            original_amount DECIMAL(18,2) NOT NULL,
            adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
            receivable_amount DECIMAL(18,2) NOT NULL,
            allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
            outstanding_amount DECIMAL(18,2) NOT NULL,
            status VARCHAR(32) NOT NULL,
            version INT NOT NULL DEFAULT 0,
            created_at TIMESTAMP NOT NULL,
            updated_at TIMESTAMP NOT NULL,
            UNIQUE (tenant_id, receivable_no),
            UNIQUE (tenant_id, bill_id, charge_type)
          )
          """);
    }
    return ds;
  }

  private static FinanceEnterpriseService newService(JdbcDataSource ds) {
    AtomicLong ids = new AtomicLong(5000L);
    Clock clock = Clock.fixed(Instant.parse("2026-12-28T03:00:00Z"), ZoneOffset.UTC);
    return new FinanceEnterpriseService(ds, ids::incrementAndGet, clock);
  }

  @Test
  void increasedDepositCarriesOverCreatesTopUpReceivableAndSettlesOnReceipt() throws Exception {
    JdbcDataSource ds = initDb();
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO security_deposit_account VALUES (1, 100, 9001, 1001, 'CNY', 12000.00, 12000.00, 0, 0, 0, 12000.00, 'HELD', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }
    FinanceEnterpriseService svc = newService(ds);

    var res = svc.carryoverDepositForRenewal(
        100L, 9001L, 9002L, new BigDecimal("22400.00"), null, true,
        LocalDate.of(2027, 1, 5), "续租押金提高结转补差", 1001L);

    assertFalse(res.idempotentReplay());
    assertEquals("INCREASED_TOP_UP", res.scenario());
    assertEquals(new BigDecimal("12000.00"), res.carryoverAmount());
    assertEquals(new BigDecimal("10400.00"), res.shortfallAmount());
    assertEquals(new BigDecimal("0.00"), res.excessRefundableAmount());
    assertEquals("CARRIED_OVER", res.sourceAccount().status());
    assertEquals(new BigDecimal("0.00"), res.sourceAccount().availableBalance());
    assertEquals("TOP_UP_REQUIRED", res.targetAccount().status());
    assertEquals(new BigDecimal("12000.00"), res.targetAccount().availableBalance());
    assertEquals("AR-DEP-TOPUP-9002", res.topUpReceivableNo());
    assertNotNull(res.topUpReceivableId());

    // Idempotent replay returns exact same receivable without double transfer
    var replay = svc.carryoverDepositForRenewal(
        100L, 9001L, 9002L, new BigDecimal("22400.00"), null, true,
        LocalDate.of(2027, 1, 5), "retry", 1001L);
    assertTrue(replay.idempotentReplay());
    assertEquals(res.topUpReceivableId(), replay.topUpReceivableId());

    // Receivable row persisted with sentinel bill_id = -9002 and DEPOSIT_TOP_UP
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT bill_id, charge_type, receivable_amount, status FROM receivable WHERE tenant_id=100 AND receivable_no='AR-DEP-TOPUP-9002'")) {
      assertTrue(rs.next());
      assertEquals(-9002L, rs.getLong(1));
      assertEquals("DEPOSIT_TOP_UP", rs.getString(2));
      assertEquals(new BigDecimal("10400.00"), rs.getBigDecimal(3));
      assertEquals("OPEN", rs.getString(4));
    }

    // Partial top-up receipt (¥5,000) keeps TOP_UP_REQUIRED
    var p1 = svc.recordDepositTopUpReceipt(100L, 9002L, 0, new BigDecimal("5000.00"), "BANK-001", "首笔补差", 1001L);
    assertEquals("TOP_UP_REQUIRED", p1.account().status());
    assertEquals(new BigDecimal("5400.00"), p1.remainingShortfall());

    // Second top-up receipt (¥5,400) promotes status automatically to HELD
    var p2 = svc.recordDepositTopUpReceipt(100L, 9002L, 1, new BigDecimal("5400.00"), "BANK-002", "尾笔补差", 1001L);
    assertEquals("HELD", p2.account().status());
    assertEquals(new BigDecimal("22400.00"), p2.account().availableBalance());
    assertEquals(new BigDecimal("0.00"), p2.remainingShortfall());

    // Duplicate paymentRef is idempotent
    var p2Dup = svc.recordDepositTopUpReceipt(100L, 9002L, 2, new BigDecimal("5400.00"), "BANK-002", "dup", 1001L);
    assertTrue(p2Dup.idempotentReplay());
  }

  @Test
  void decreasedAndUnchangedAndCustomerMismatchGuard() throws Exception {
    JdbcDataSource ds = initDb();
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO security_deposit_account VALUES (1, 100, 8001, 1001, 'CNY', 15000.00, 15000.00, 0, 0, 0, 15000.00, 'HELD', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO security_deposit_account VALUES (2, 100, 8002, 2002, 'CNY', 10000.00, 0.00, 0, 0, 0, 0.00, 'TOP_UP_REQUIRED', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }
    FinanceEnterpriseService svc = newService(ds);

    // Cross-customer transfer rejected
    BusinessException mismatch = assertThrows(BusinessException.class, () ->
        svc.carryoverDepositForRenewal(100L, 8001L, 8002L, new BigDecimal("10000.00"), null, true, null, null, 1001L));
    assertEquals("DEPOSIT_CUSTOMER_MISMATCH", mismatch.error().code());

    // Decreased deposit leaves ¥5,000 refundable on source account, zero top-up receivable
    var dec = svc.carryoverDepositForRenewal(
        100L, 8001L, 8003L, new BigDecimal("10000.00"), null, true, null, "降租结转", 1001L);
    assertEquals("DECREASED_REFUNDABLE", dec.scenario());
    assertEquals(new BigDecimal("10000.00"), dec.carryoverAmount());
    assertEquals(new BigDecimal("5000.00"), dec.excessRefundableAmount());
    assertEquals("PARTIALLY_DEDUCTED", dec.sourceAccount().status());
    assertEquals("HELD", dec.targetAccount().status());
    assertNull(dec.topUpReceivableNo());

    // Remaining ¥5,000 carried over evenly to another lease -> UNCHANGED
    var same = svc.carryoverDepositForRenewal(
        100L, 8001L, 8004L, new BigDecimal("5000.00"), null, true, null, "等额结转", 1001L);
    assertEquals("UNCHANGED", same.scenario());
    assertEquals("CARRIED_OVER", same.sourceAccount().status());
    assertEquals("HELD", same.targetAccount().status());
  }
}
