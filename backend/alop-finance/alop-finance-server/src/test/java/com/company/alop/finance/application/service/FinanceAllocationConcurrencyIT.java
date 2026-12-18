package com.company.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mysql.cj.jdbc.MysqlDataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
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
 * FIN-001 real MySQL 8.4 concurrent allocation + balanced ledger test.
 */
class FinanceAllocationConcurrencyIT {

  @Test
  void preventsOverAllocationAndMaintainsBalancedLedgerUnderConcurrency() throws Exception {
    String jdbcUrl = System.getProperty("alop.mysql.jdbcUrl");
    String password = System.getProperty("alop.mysql.password");
    Assumptions.assumeTrue(jdbcUrl != null && !jdbcUrl.isBlank(), "Requires Docker MySQL system properties");

    MysqlDataSource ds = new MysqlDataSource();
    ds.setURL(jdbcUrl);
    ds.setUser("root");
    ds.setPassword(password);

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("DELETE FROM accounting_line WHERE tenant_id = 8803");
      st.execute("DELETE FROM accounting_entry WHERE tenant_id = 8803");
      st.execute("DELETE FROM payment_allocation WHERE tenant_id = 8803");
      st.execute("DELETE FROM collection_record WHERE tenant_id = 8803");
      st.execute("DELETE FROM receivable WHERE tenant_id = 8803");
    }

    AtomicLong ids = new AtomicLong(883000L);
    FinanceAllocationService service = new FinanceAllocationService(ds, ids::incrementAndGet, Clock.systemUTC());
    long recvId = service.createReceivable(8803L, "AR-CONC-1", 300L, 200L, 100L, "RENT", LocalDate.of(2026, 12, 10), new BigDecimal("5000.00"));
    long colId = service.createCollection(8803L, "COL-CONC-1", 300L, "PAYMENT", 500L, "CNY", new BigDecimal("5000.00"));

    int threads = 20;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger succeeded = new AtomicInteger();

    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      futures.add(pool.submit(() -> {
        ready.countDown();
        try {
          go.await();
          service.allocateAndPostLedger(8803L, colId, 0, recvId, 0, new BigDecimal("5000.00"), "CNY", 1L);
          succeeded.incrementAndGet();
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

    assertEquals(1, succeeded.get());
    assertEquals(new BigDecimal("0.00"), service.findReceivableOutstanding(8803L, recvId));

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT SUM(CASE WHEN direction='DEBIT' THEN amount ELSE 0 END) AS d, "
                 + "SUM(CASE WHEN direction='CREDIT' THEN amount ELSE 0 END) AS c "
                 + "FROM accounting_line WHERE tenant_id = 8803")) {
      rs.next();
      assertEquals(new BigDecimal("5000.00"), rs.getBigDecimal("d"));
      assertEquals(new BigDecimal("5000.00"), rs.getBigDecimal("c"));
    }
  }
}
