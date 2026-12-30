package cc.ivera.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

/**
 * Multi-threaded concurrency regression suite verifying lock-free CAS guards across
 * invoice quota reservation, refund reservation, allocation reversal, and deposit withdraw/settlement.
 */
class FinanceConcurrencyHardeningTest {

  private static JdbcDataSource newSchema() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:finconc_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE receivable (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, receivable_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, bill_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, due_date DATE NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0, receivable_amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, outstanding_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE collection_record (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, collection_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, unallocated_amount DECIMAL(18,2) NOT NULL, collection_date TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE payment_allocation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_id BIGINT NOT NULL, receivable_id BIGINT NOT NULL, allocation_amount DECIMAL(18,2) NOT NULL, reserved_invoice_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, allocation_type VARCHAR(32) NOT NULL, operator_id BIGINT NULL, allocated_at TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE allocation_reversal (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, original_allocation_id BIGINT NOT NULL, reversal_amount DECIMAL(18,2) NOT NULL, reason VARCHAR(512) NOT NULL, operator_id BIGINT NOT NULL, reversed_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE accounting_entry (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, entry_no VARCHAR(64) NOT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, posting_type VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL, posting_date DATE NOT NULL, status VARCHAR(32) NOT NULL, description VARCHAR(512) NULL)");
      st.execute("CREATE TABLE accounting_line (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, entry_id BIGINT NOT NULL, account_code VARCHAR(64) NOT NULL, direction VARCHAR(8) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL)");
      st.execute("CREATE TABLE invoice_quota_reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, allocation_id BIGINT NOT NULL, invoice_application_id BIGINT NOT NULL, reserved_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, UNIQUE (tenant_id, invoice_application_id))");
      st.execute("CREATE TABLE refund_amount_reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_no VARCHAR(64) NOT NULL, refund_request_id VARCHAR(128) NOT NULL, payment_order_id BIGINT NOT NULL, original_payment_transaction_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, reserved_amount DECIMAL(18,2) NOT NULL, confirmed_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, UNIQUE (tenant_id, refund_request_id))");
      st.execute("CREATE TABLE refund_reservation_target (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, refund_reservation_id BIGINT NOT NULL, target_type VARCHAR(32) NOT NULL, target_id BIGINT NOT NULL, reserved_amount DECIMAL(18,2) NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE security_deposit_account (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, required_amount DECIMAL(18,2) NOT NULL, received_amount DECIMAL(18,2) NOT NULL DEFAULT 0, deducted_amount DECIMAL(18,2) NOT NULL DEFAULT 0, refunded_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, available_balance DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE security_deposit_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, deposit_account_id BIGINT NOT NULL, transaction_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, occurred_at TIMESTAMP NOT NULL, reason VARCHAR(512) NULL, idempotency_key VARCHAR(128) NULL, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL)");
    }
    return ds;
  }

  @Test
  void concurrentInvoiceQuotaReservationAllowsStrictlyOneWinnerAndBlocksReversal() throws Exception {
    JdbcDataSource ds = newSchema();
    AtomicLong ids = new AtomicLong(1000L);
    FinanceAllocationService svc = new FinanceAllocationService(ds, ids::incrementAndGet, Clock.systemUTC());

    long recvId = svc.createReceivable(100L, "AR-INV-1", 10L, 20L, 30L, "RENT", LocalDate.of(2026, 12, 31), new BigDecimal("1000.00"));
    long colId = svc.createCollection(100L, "COL-INV-1", 10L, "PAYMENT", 40L, "CNY", new BigDecimal("1000.00"));
    long allocId = svc.allocateAndPostLedger(100L, colId, 0, recvId, 0, new BigDecimal("1000.00"), "CNY", 1L);

    int threads = 12;
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger winners = new AtomicInteger();
    AtomicInteger rejected = new AtomicInteger();
    AtomicLong winningAppId = new AtomicLong();
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<?>> futs = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        final long appId = 5000L + i;
        futs.add(pool.submit(() -> {
          ready.countDown();
          try {
            go.await();
            svc.reserveInvoiceQuota(100L, appId, allocId, new BigDecimal("1000.00"));
            winners.incrementAndGet();
            winningAppId.set(appId);
          } catch (BusinessException ex) {
            if ("INVOICE_QUOTA_EXCEEDED".equals(ex.error().code())) {
              rejected.incrementAndGet();
            } else {
              throw new RuntimeException(ex);
            }
          } catch (Exception ex) {
            throw new RuntimeException(ex);
          }
        }));
      }
      ready.await();
      go.countDown();
      for (Future<?> f : futs) f.get();
    } finally {
      pool.shutdownNow();
    }

    assertEquals(1, winners.get(), "Strictly 1 concurrent invoice quota reservation may win");
    assertEquals(threads - 1, rejected.get());

    // Allocation cannot be reversed while invoice quota is reserved
    assertThrows(BusinessException.class, () -> svc.reverseAllocation(100L, allocId, "try reverse", 1L));

    // Releasing quota restores allocation eligibility and permits reversal
    var released = svc.releaseInvoiceQuota(100L, winningAppId.get());
    assertEquals("RELEASED", released.status());
    assertEquals(new BigDecimal("1000.00"), svc.checkInvoiceEligibility(100L, allocId).availableAmount());
    assertTrue(svc.reverseAllocation(100L, allocId, "reverse after release", 1L) > 0);
  }

  @Test
  void concurrentRefundReservationAllowsStrictlyOneWinnerAndReleaseRestoresQuota() throws Exception {
    JdbcDataSource ds = newSchema();
    AtomicLong ids = new AtomicLong(2000L);
    FinanceAllocationService svc = new FinanceAllocationService(ds, ids::incrementAndGet, Clock.systemUTC());

    long recvId = svc.createReceivable(100L, "AR-REF-1", 10L, 20L, 31L, "RENT", LocalDate.of(2026, 12, 31), new BigDecimal("1000.00"));
    long colId = svc.createCollection(100L, "COL-REF-1", 10L, "PAYMENT", 41L, "CNY", new BigDecimal("1000.00"));
    long allocId = svc.allocateAndPostLedger(100L, colId, 0, recvId, 0, new BigDecimal("1000.00"), "CNY", 1L);

    int threads = 12;
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger winners = new AtomicInteger();
    AtomicInteger rejected = new AtomicInteger();
    List<String> winningResNos = java.util.Collections.synchronizedList(new ArrayList<>());
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<?>> futs = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        final String reqId = "REF-CONC-" + i;
        futs.add(pool.submit(() -> {
          ready.countDown();
          try {
            go.await();
            var view = svc.reserveRefundAmount(100L, reqId, 9001L, 9002L, 10L,
                new BigDecimal("1000.00"), "CNY", List.of(allocId));
            winners.incrementAndGet();
            winningResNos.add(view.reservationNo());
          } catch (BusinessException ex) {
            if ("INSUFFICIENT_REFUNDABLE_AMOUNT".equals(ex.error().code())) {
              rejected.incrementAndGet();
            } else {
              throw new RuntimeException(ex);
            }
          } catch (Exception ex) {
            throw new RuntimeException(ex);
          }
        }));
      }
      ready.await();
      go.countDown();
      for (Future<?> f : futs) f.get();
    } finally {
      pool.shutdownNow();
    }

    assertEquals(1, winners.get(), "Strictly 1 concurrent refund reservation may win");
    assertEquals(threads - 1, rejected.get());

    // Release restores refundable capacity on payment_allocation
    svc.releaseRefundReservation(100L, winningResNos.get(0));
    var second = svc.reserveRefundAmount(100L, "REF-AFTER-RELEASE", 9001L, 9002L, 10L,
        new BigDecimal("1000.00"), "CNY", List.of(allocId));
    assertEquals("RESERVED", second.status());
  }

  @Test
  void concurrentDepositWithdrawPreventsDoubleSpendAndClosedAccountIgnoresLateFailedCallback() throws Exception {
    JdbcDataSource ds = newSchema();
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO security_deposit_account VALUES (7001, 100, 8001, 501, 'CNY', 5000.00, 5000.00, 0.00, 0.00, 0.00, 5000.00, 'PAID', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }
    AtomicLong ids = new AtomicLong(3000L);
    FinanceEnterpriseService ent = new FinanceEnterpriseService(ds, ids::incrementAndGet, Clock.systemUTC());
    ent.setPaymentWithdrawPort(req -> new FinancePaymentWithdrawPort.CreateDepositWithdrawRes(req.withdrawNo(), "PENDING_REVIEW", null));

    int threads = 8;
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger winners = new AtomicInteger();
    AtomicInteger conflicts = new AtomicInteger();
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<?>> futs = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        futs.add(pool.submit(() -> {
          ready.countDown();
          try {
            go.await();
            ent.createDepositWithdrawOrder(100L, 8001L, new BigDecimal("5000.00"),
                "BANK_FALLBACK", "张三", "62220001", "招行", null, "退押金", 1L);
            winners.incrementAndGet();
          } catch (BusinessException ex) {
            conflicts.incrementAndGet();
          } catch (Exception ex) {
            throw new RuntimeException(ex);
          }
        }));
      }
      ready.await();
      go.countDown();
      for (Future<?> f : futs) f.get();
    } finally {
      pool.shutdownNow();
    }

    assertEquals(1, winners.get(), "Only 1 concurrent deposit withdraw reservation may succeed");
    assertEquals(threads - 1, conflicts.get());

    // SUCCEEDED closes the deposit; late FAILED callback must NOT reopen or downgrade CLOSED
    var okRes = ent.applyDepositWithdrawStatus(100L, 7001L, 901L, "WD-DEP-8001-V0", "SUCCEEDED",
        new BigDecimal("5000.00"), "CNY", "BNK-1", null, 2L);
    assertEquals("CLOSED", okRes.depositStatus());

    var lateFail = ent.applyDepositWithdrawStatus(100L, 7001L, 901L, "WD-DEP-8001-V0", "FAILED",
        new BigDecimal("5000.00"), "CNY", null, "stale error", 2L);
    assertEquals("CLOSED", lateFail.depositStatus());
    assertTrue(lateFail.idempotentReplay());
  }
}
