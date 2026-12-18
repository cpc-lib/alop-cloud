package com.company.alop.payment.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mysql.cj.jdbc.MysqlDataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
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
 * PAY-001 real MySQL 8.4 100-concurrency callback stress test:
 * 100 concurrent identical callbacks -> strictly 1 SUCCEEDED transition, 1 payment_transaction row.
 */
class PaymentCallbackConcurrencyIT {

  @Test
  void processes100ConcurrentIdenticalCallbacksIdempotently() throws Exception {
    String jdbcUrl = System.getProperty("alop.mysql.jdbcUrl");
    String password = System.getProperty("alop.mysql.password");
    Assumptions.assumeTrue(jdbcUrl != null && !jdbcUrl.isBlank(), "Requires Docker MySQL system properties");

    MysqlDataSource ds = new MysqlDataSource();
    ds.setURL(jdbcUrl);
    ds.setUser("root");
    ds.setPassword(password);

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("DELETE FROM payment_callback_log WHERE tenant_id = 8802");
      st.execute("DELETE FROM payment_transaction WHERE tenant_id = 8802");
      st.execute("DELETE FROM payment_order WHERE tenant_id = 8802");
    }

    AtomicLong ids = new AtomicLong(882000L);
    PaymentService service = new PaymentService(ds, ids::incrementAndGet, Clock.systemUTC());
    service.createOrder(8802L, "PAY-CONC-001", 300L, "WECHAT", "CNY", new BigDecimal("9500.00"), "idem-conc-1");

    int threads = 100;
    ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger succeeded = new AtomicInteger();

    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      futures.add(pool.submit(() -> {
        ready.countDown();
        try {
          go.await();
          String res = service.processCallback(
              8802L, "PAY-CONC-001", "WECHAT", "WX-CONC-TRADE-1",
              new BigDecimal("9500.00"), "CNY", true, "sha256-body");
          if ("SUCCEEDED".equals(res)) {
            succeeded.incrementAndGet();
          }
        } catch (Exception ignored) {
          // Concurrent duplicate key / optimistic lock conflict is expected under 100x contention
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
    assertEquals("SUCCEEDED", service.findByPaymentNo(8802L, "PAY-CONC-001").orElseThrow().status());

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM payment_transaction WHERE tenant_id = 8802")) {
      rs.next();
      assertEquals(1, rs.getInt(1));
    }
  }
}
