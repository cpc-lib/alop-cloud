package cc.ivera.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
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
      st.execute("CREATE TABLE payment_allocation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_id BIGINT NOT NULL, receivable_id BIGINT NOT NULL, allocation_amount DECIMAL(18,2) NOT NULL, reserved_invoice_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, allocation_type VARCHAR(32) NOT NULL, operator_id BIGINT, allocated_at TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE accounting_entry (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, entry_no VARCHAR(64) NOT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, posting_type VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL, posting_date DATE NOT NULL, status VARCHAR(32) NOT NULL, description VARCHAR(512))");
      st.execute("CREATE TABLE accounting_line (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, entry_id BIGINT NOT NULL, account_code VARCHAR(64) NOT NULL, direction VARCHAR(8) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL)");
      st.execute("CREATE TABLE allocation_reversal (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, original_allocation_id BIGINT NOT NULL, reversal_amount DECIMAL(18,2) NOT NULL, reason VARCHAR(512) NOT NULL, operator_id BIGINT NOT NULL, reversed_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE refund_amount_reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_no VARCHAR(64) NOT NULL, refund_request_id VARCHAR(128) NOT NULL, payment_order_id BIGINT NOT NULL, original_payment_transaction_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, reserved_amount DECIMAL(18,2) NOT NULL, confirmed_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE refund_reservation_target (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, refund_reservation_id BIGINT NOT NULL, target_type VARCHAR(32) NOT NULL, target_id BIGINT NOT NULL, reserved_amount DECIMAL(18,2) NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE invoice_quota_reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, allocation_id BIGINT NOT NULL, invoice_application_id BIGINT NOT NULL, reserved_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE reconciliation_batch (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, batch_no VARCHAR(64) NOT NULL, channel VARCHAR(32) NOT NULL, statement_date DATE NOT NULL, status VARCHAR(32) NOT NULL, total_channel_count BIGINT NOT NULL DEFAULT 0, total_local_count BIGINT NOT NULL DEFAULT 0, matched_count BIGINT NOT NULL DEFAULT 0, exception_count BIGINT NOT NULL DEFAULT 0, started_at TIMESTAMP NULL, finished_at TIMESTAMP NULL)");
    }

    FinanceAllocationService service = new FinanceAllocationService(
        ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    long recvId = service.createReceivable(10L, "AR-001", 300L, 200L, 100L, "RENT", LocalDate.of(2026, 12, 10), new BigDecimal("9500.00"));
    long otherCustomerReceivable = service.createReceivable(
        10L, "AR-002", 301L, 200L, 101L, "RENT", LocalDate.of(2026, 12, 10), new BigDecimal("100.00"));
    assertEquals(1, service.listReceivables(10L, 300L, 200L, "OPEN").size());
    assertEquals(new BigDecimal("9500.00"), service.quotePaymentTargets(10L, 300L,
        List.of(new FinanceAllocationService.PaymentTargetItemCmd("RECEIVABLE", recvId, null))).totalAmount());

    long colId = service.createCollection(10L, "COL-001", 300L, "PAYMENT", 500L, "CNY", new BigDecimal("9500.00"));

    assertThrows(BusinessException.class, () -> service.allocateAndPostLedger(
        10L, colId, 0, otherCustomerReceivable, 0, new BigDecimal("100.00"), "CNY", 1L));

    // Over-allocation rejected atomically
    assertThrows(BusinessException.class, () -> service.allocateAndPostLedger(
        10L, colId, 0, recvId, 0, new BigDecimal("10000.00"), "CNY", 1L));
    assertEquals(new BigDecimal("9500.00"), service.findReceivableOutstanding(10L, recvId));

    // Exact allocation succeeds and zeroes outstanding
    long allocId = service.allocateAndPostLedger(10L, colId, 0, recvId, 0, new BigDecimal("9500.00"), "CNY", 1L);
    assertEquals(new BigDecimal("0.00"), service.findReceivableOutstanding(10L, recvId));
    assertEquals("SETTLED", service.listReceivables(10L, 300L, 200L, "SETTLED").get(0).status());

    // Invoice eligibility, quota reservation, refund reservation, reconciliation & reversal
    assertEquals(new BigDecimal("9500.00"), service.checkInvoiceEligibility(10L, allocId).availableAmount());
    assertEquals("RESERVED", service.reserveInvoiceQuota(10L, 701L, allocId, new BigDecimal("5000.00")).status());
    FinanceAllocationService.RefundReservationView rr = service.reserveRefundAmount(
        10L, "ref-req-001", 500L, 501L, 300L, new BigDecimal("2000.00"), "CNY", List.of(allocId));
    FinanceAllocationService.RefundReservationView limited = service.reserveRefundAmount(
        10L, "ref-req-002", 500L, 501L, 300L, new BigDecimal("100.00"), "CNY", List.of(allocId));
    assertThrows(BusinessException.class, () -> service.confirmRefundReservation(
        10L, limited.reservationNo(), new BigDecimal("100.01")));
    assertEquals("RESERVED", service.reserveRefundAmount(
        10L, "ref-req-002", 500L, 501L, 300L, new BigDecimal("100.00"), "CNY", List.of(allocId)).status());
    assertEquals("CONFIRMED", service.confirmRefundReservation(10L, rr.reservationNo(), new BigDecimal("2000.00")).status());
    assertEquals("COMPLETED", service.runReconciliationBatch(10L, "WECHAT", LocalDate.of(2026, 12, 18)).status());

    // Allocation with active invoice/refund reservations MUST NOT be reversed
    assertThrows(BusinessException.class, () -> service.reverseAllocation(10L, allocId, "blocked while reserved", 1L));

    // Reversal succeeds cleanly on a clean unreserved allocation
    long revRecvId = service.createReceivable(10L, "AR-003", 300L, 200L, 102L, "RENT", LocalDate.of(2026, 12, 15), new BigDecimal("3000.00"));
    long revColId = service.createCollection(10L, "COL-002", 300L, "PAYMENT", 501L, "CNY", new BigDecimal("3000.00"));
    long revAllocId = service.allocateAndPostLedger(10L, revColId, 0, revRecvId, 0, new BigDecimal("3000.00"), "CNY", 1L);
    service.reverseAllocation(10L, revAllocId, "reclassify", 1L);
    assertEquals(new BigDecimal("3000.00"), service.findReceivableOutstanding(10L, revRecvId));

    // Past-due receivable transitions to OVERDUE via optimistic CAS (and idempotent repeat = 0)
    assertEquals(2, service.markOverdueReceivables(10));
    assertEquals(0, service.markOverdueReceivables(10));
    assertEquals(1, service.listReceivables(10L, 300L, 200L, "OVERDUE").size());
  }
}
