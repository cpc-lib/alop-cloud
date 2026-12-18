package com.company.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class FinanceAllocationServiceTest {

  @Test
  void allocatesAtomicallyWithBalancedLedgerAndRejectsOverAllocation() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:fin_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE receivable (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, receivable_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, bill_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, due_date DATE NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0, receivable_amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, outstanding_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE collection_record (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, collection_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, unallocated_amount DECIMAL(18,2) NOT NULL, collection_date TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE payment_allocation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_id BIGINT NOT NULL, receivable_id BIGINT NOT NULL, allocation_amount DECIMAL(18,2) NOT NULL, allocation_type VARCHAR(32) NOT NULL, operator_id BIGINT, allocated_at TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE accounting_entry (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, entry_no VARCHAR(64) NOT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, posting_type VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL, posting_date DATE NOT NULL, status VARCHAR(32) NOT NULL, description VARCHAR(512))");
      st.execute("CREATE TABLE accounting_line (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, entry_id BIGINT NOT NULL, account_code VARCHAR(64) NOT NULL, direction VARCHAR(8) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL)");
    }

    FinanceAllocationService service = new FinanceAllocationService(
        ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    long recvId = service.createReceivable(10L, "AR-001", 300L, 200L, 100L, "RENT", LocalDate.of(2026, 12, 10), new BigDecimal("9500.00"));
    long colId = service.createCollection(10L, "COL-001", 300L, "PAYMENT", 500L, "CNY", new BigDecimal("9500.00"));

    // Over-allocation rejected atomically
    assertThrows(BusinessException.class, () -> service.allocateAndPostLedger(
        10L, colId, 0, recvId, 0, new BigDecimal("10000.00"), "CNY", 1L));
    assertEquals(new BigDecimal("9500.00"), service.findReceivableOutstanding(10L, recvId));

    // Exact allocation succeeds and zeroes outstanding
    service.allocateAndPostLedger(10L, colId, 0, recvId, 0, new BigDecimal("9500.00"), "CNY", 1L);
    assertEquals(new BigDecimal("0.00"), service.findReceivableOutstanding(10L, recvId));
  }
}
