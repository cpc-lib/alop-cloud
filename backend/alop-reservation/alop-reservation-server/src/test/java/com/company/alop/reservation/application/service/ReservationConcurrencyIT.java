package com.company.alop.reservation.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mysql.cj.jdbc.MysqlDataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * INV-RES-001 real MySQL 8.4 100-concurrency stress test:
 * 100 concurrent threads compete to reserve overlapping slots across a conflict group ->
 * strictly 1 succeeds, 99 fail closed, and only 1 HELD occupancy exists.
 */
class ReservationConcurrencyIT {

  @Test
  void allowsStrictlyOneBookingUnder1000ConcurrentCompetingRequests() throws Exception {
    String jdbcUrl = System.getProperty("alop.mysql.jdbcUrl");
    String password = System.getProperty("alop.mysql.password");
    Assumptions.assumeTrue(jdbcUrl != null && !jdbcUrl.isBlank(), "Requires Docker MySQL system properties");

    MysqlDataSource ds = new MysqlDataSource();
    ds.setURL(jdbcUrl);
    ds.setUser("root");
    ds.setPassword(password);

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("DELETE FROM reservation_item WHERE tenant_id = 8801");
      st.execute("DELETE FROM reservation WHERE tenant_id = 8801");
      st.execute("DELETE FROM resource_occupancy WHERE tenant_id = 8801");
      st.execute("DELETE FROM resource_schedule_guard WHERE tenant_id = 8801");
    }

    AtomicLong ids = new AtomicLong(880000L);
    ReservationService service = new ReservationService(ds, ids::incrementAndGet, Clock.systemUTC());
    Instant start = Instant.parse("2026-12-20T00:00:00Z");
    Instant end = Instant.parse("2026-12-25T00:00:00Z");
    Instant expire = Instant.parse("2026-12-19T00:00:00Z");

    int threads = 1000;
    ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger succeeded = new AtomicInteger();
    AtomicInteger rejected = new AtomicInteger();

    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      final int idx = i;
      futures.add(pool.submit(() -> {
        ready.countDown();
        try {
          go.await();
          long targetRes = (idx % 2 == 0) ? 100L : 101L;
          long peerRes = (idx % 2 == 0) ? 101L : 100L;
          service.createReservation(
              8801L, "RES-CONC-" + idx, 500L + idx, 600L, expire,
              List.of(new ReservationService.ReservationItemCmd(
                  targetRes, 700L, start, end, new BigDecimal("5000.00"), Set.of(peerRes))));
          succeeded.incrementAndGet();
        } catch (Exception ex) {
          rejected.incrementAndGet();
        }
      }));
    }
    ready.await();
    go.countDown();
    for (Future<?> f : futures) {
      f.get();
    }
    pool.shutdown();

    assertEquals(1, succeeded.get(), "Exactly 1 of 1000 concurrent overlapping reservations must succeed");
    assertEquals(threads - 1, rejected.get());

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM resource_occupancy WHERE tenant_id = 8801 AND status = 'HELD'")) {
      rs.next();
      assertEquals(1, rs.getInt(1));
    }
  }
}
