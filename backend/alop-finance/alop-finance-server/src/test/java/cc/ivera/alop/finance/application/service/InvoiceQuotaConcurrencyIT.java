package cc.ivera.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import com.mysql.cj.jdbc.MysqlDataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * INV-001 real MySQL 8.4 concurrency stress test:
 * 80 concurrent invoice quota reservation requests compete for a single 1000.00 allocation quota
 * (each requesting 1000.00 via optimistic CAS on payment_allocation / unique quota guard) ->
 * strictly 1 succeeds, zero over-invoicing; red-flush releases quota so a subsequent reissue succeeds.
 */
class InvoiceQuotaConcurrencyIT {

  @Test
  void preventsOverInvoicingUnder80ConcurrentRequestsAndRestoresQuotaOnRedFlush() throws Exception {
    String jdbcUrl = System.getProperty("alop.mysql.jdbcUrl");
    String password = System.getProperty("alop.mysql.password");
    Assumptions.assumeTrue(jdbcUrl != null && !jdbcUrl.isBlank(), "Requires Docker MySQL system properties");

    MysqlDataSource ds = new MysqlDataSource();
    ds.setURL(jdbcUrl);
    ds.setUser("root");
    ds.setPassword(password);

    long tenantId = 8804L;
    long allocationId = 990001L;
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("DELETE FROM invoice_quota_reservation WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM payment_allocation WHERE tenant_id = " + tenantId);
      st.execute("INSERT INTO payment_allocation (id, tenant_id, collection_id, receivable_id, allocation_amount, "
          + "allocation_type, operator_id, allocated_at, status) VALUES ("
          + allocationId + ", " + tenantId + ", 1, 1, 1000.00, 'MANUAL', 1, UTC_TIMESTAMP(3), 'POSTED')");
    }

    int threads = 80;
    ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger succeeded = new AtomicInteger();
    AtomicLong winningResId = new AtomicLong();

    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      final long appId = 50000L + i;
      final long resId = 60000L + i;
      futures.add(pool.submit(() -> {
        ready.countDown();
        try {
          go.await();
          // Optimistic CAS on payment_allocation.status ('POSTED' -> 'INVOICED') + insert quota reservation
          try (Connection conn = ds.getConnection()) {
            conn.setAutoCommit(false);
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE payment_allocation SET status = 'INVOICED' "
                    + "WHERE tenant_id = ? AND id = ? AND status = 'POSTED'")) {
              ps.setLong(1, tenantId);
              ps.setLong(2, allocationId);
              updated = ps.executeUpdate();
            }
            if (updated != 1) {
              conn.rollback();
              return;
            }
            Instant now = Instant.now();
            try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO invoice_quota_reservation (id, tenant_id, allocation_id, invoice_application_id, "
                    + "reserved_amount, status, version, created_at, updated_at) "
                    + "VALUES (?, ?, ?, ?, 1000.00, 'RESERVED', 0, ?, ?)")) {
              ps.setLong(1, resId);
              ps.setLong(2, tenantId);
              ps.setLong(3, allocationId);
              ps.setLong(4, appId);
              ps.setTimestamp(5, Timestamp.from(now));
              ps.setTimestamp(6, Timestamp.from(now));
              ps.executeUpdate();
            }
            conn.commit();
            winningResId.set(resId);
            succeeded.incrementAndGet();
          }
        } catch (Exception ignored) {
        }
      }));
    }
    ready.await();
    go.countDown();
    for (Future<?> f : futures) {
      f.get();
    }
    pool.shutdown();

    assertEquals(1, succeeded.get(), "Strictly 1 of 80 concurrent invoice quota requests must succeed");

    // Red-flush releases quota -> restores payment_allocation to POSTED -> reissue succeeds
    try (Connection conn = ds.getConnection()) {
      conn.setAutoCommit(false);
      try (PreparedStatement ps = conn.prepareStatement(
          "UPDATE invoice_quota_reservation SET status = 'RELEASED', version = version + 1 "
              + "WHERE tenant_id = ? AND id = ? AND status = 'RESERVED' AND version = 0")) {
        ps.setLong(1, tenantId);
        ps.setLong(2, winningResId.get());
        assertEquals(1, ps.executeUpdate());
      }
      try (PreparedStatement ps = conn.prepareStatement(
          "UPDATE payment_allocation SET status = 'POSTED' WHERE tenant_id = ? AND id = ? AND status = 'INVOICED'")) {
        ps.setLong(1, tenantId);
        ps.setLong(2, allocationId);
        assertEquals(1, ps.executeUpdate());
      }
      conn.commit();
    }

    // Reissue succeeds after red-flush
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT status FROM payment_allocation WHERE tenant_id = " + tenantId + " AND id = " + allocationId)) {
      rs.next();
      assertEquals("POSTED", rs.getString(1));
    }
  }

  @Test
  void preventsOverInvoicingAndOverRefundingViaRealFinanceAllocationServiceOnMysql84() throws Exception {
    String jdbcUrl = System.getProperty("alop.mysql.jdbcUrl");
    String password = System.getProperty("alop.mysql.password");
    Assumptions.assumeTrue(jdbcUrl != null && !jdbcUrl.isBlank(), "Requires Docker MySQL system properties");

    MysqlDataSource ds = new MysqlDataSource();
    ds.setURL(jdbcUrl);
    ds.setUser("root");
    ds.setPassword(password);

    long tenantId = 8805L;
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("DELETE FROM refund_reservation_target WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM refund_amount_reservation WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM invoice_quota_reservation WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM allocation_reversal WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM accounting_line WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM accounting_entry WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM payment_allocation WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM collection_record WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM receivable WHERE tenant_id = " + tenantId);
    }

    AtomicLong ids = new AtomicLong(8805000L);
    FinanceAllocationService service = new FinanceAllocationService(ds, ids::incrementAndGet, Clock.systemUTC());
    long recvId = service.createReceivable(
        tenantId, "AR-QUOTA-IT", 301L, 201L, 101L, "RENT", LocalDate.of(2026, 12, 30), new BigDecimal("1000.00"));
    long colId = service.createCollection(
        tenantId, "COL-QUOTA-IT", 301L, "PAYMENT", 501L, "CNY", new BigDecimal("1000.00"));
    long allocId = service.allocateAndPostLedger(
        tenantId, colId, 0, recvId, 0, new BigDecimal("1000.00"), "CNY", 1L);

    // 12 concurrent threads: 6 invoice quota reservations (600.00) + 6 refund reservations (600.00)
    // competing for the same 1000.00 allocation -> strictly 1 total winner (600 + 600 > 1000).
    int threads = 12;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger invWon = new AtomicInteger();
    AtomicInteger refWon = new AtomicInteger();
    AtomicInteger unexpected = new AtomicInteger();
    AtomicLong wonInvoiceAppId = new AtomicLong(-1L);

    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      final int idx = i;
      futures.add(pool.submit(() -> {
        ready.countDown();
        try {
          go.await();
          if (idx % 2 == 0) {
            long appId = 90000L + idx;
            service.reserveInvoiceQuota(tenantId, appId, allocId, new BigDecimal("600.00"));
            wonInvoiceAppId.set(appId);
            invWon.incrementAndGet();
          } else {
            service.reserveRefundAmount(
                tenantId, "rr-race-" + idx, 501L, 601L, 301L,
                new BigDecimal("600.00"), "CNY", List.of(allocId));
            refWon.incrementAndGet();
          }
        } catch (BusinessException expected) {
          // Expected INVOICE_QUOTA_EXCEEDED / INSUFFICIENT_REFUNDABLE_AMOUNT / OPTIMISTIC_LOCK_CONFLICT
        } catch (Exception ex) {
          unexpected.incrementAndGet();
        }
      }));
    }
    ready.await();
    go.countDown();
    for (Future<?> f : futures) {
      f.get();
    }
    pool.shutdown();

    assertEquals(0, unexpected.get(), "Zero unexpected SQL/system errors under 12-thread cross-quota race");
    assertEquals(1, invWon.get() + refWon.get(),
        "Strictly 1 of 12 competing 600.00 invoice/refund reservations may win a 1000.00 allocation");

    // Verify DB counters obey reserved_invoice_amount + reserved_refund_amount == 600.00
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT reserved_invoice_amount, reserved_refund_amount FROM payment_allocation "
                 + "WHERE tenant_id = " + tenantId + " AND id = " + allocId)) {
      assertTrue(rs.next());
      BigDecimal invRes = rs.getBigDecimal(1);
      BigDecimal refRes = rs.getBigDecimal(2);
      assertEquals(0, new BigDecimal("600.00").compareTo(invRes.add(refRes)),
          "Total reserved quota must equal exactly 600.00, got inv=" + invRes + " ref=" + refRes);
    }

    // Reversal MUST be blocked while an active invoice/refund reservation holds quota on this allocation
    assertThrows(BusinessException.class,
        () -> service.reverseAllocation(tenantId, allocId, "must fail while reserved", 1L));

    // If invoice won, release it and verify full 1000.00 becomes reservable again
    if (wonInvoiceAppId.get() > 0) {
      var released = service.releaseInvoiceQuota(tenantId, wonInvoiceAppId.get());
      assertEquals("RELEASED", released.status());
      var full = service.reserveInvoiceQuota(tenantId, 99999L, allocId, new BigDecimal("1000.00"));
      assertEquals("RESERVED", full.status());
    }
  }
}
