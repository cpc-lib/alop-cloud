package cc.ivera.alop.payment.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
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

  @Test
  void rejectsDuplicateChannelTradeAcrossTwoOrdersAndPreventsOverRefundUnder12ThreadsOnMysql84() throws Exception {
    String jdbcUrl = System.getProperty("alop.mysql.jdbcUrl");
    String password = System.getProperty("alop.mysql.password");
    Assumptions.assumeTrue(jdbcUrl != null && !jdbcUrl.isBlank(), "Requires Docker MySQL system properties");

    MysqlDataSource ds = new MysqlDataSource();
    ds.setURL(jdbcUrl);
    ds.setUser("root");
    ds.setPassword(password);

    long tenantId = 8806L;
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("DELETE FROM refund_transaction WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM refund_order WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM payment_callback_log WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM payment_transaction WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM payment_attempt WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM payment_business_relation WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM payment_order WHERE tenant_id = " + tenantId);
    }

    AtomicLong ids = new AtomicLong(8806000L);
    PaymentLifecycleService lifecycle = new PaymentLifecycleService(ds, ids::incrementAndGet, Clock.systemUTC());

    var order1 = lifecycle.createPaymentIntent(
        tenantId, 301L, "WECHAT_NATIVE", new BigDecimal("1000.00"), "idem-dup-1",
        List.of(new PaymentLifecycleService.BusinessTargetCmd("BILL", 1L, new BigDecimal("1000.00"))));
    var order2 = lifecycle.createPaymentIntent(
        tenantId, 302L, "WECHAT_NATIVE", new BigDecimal("1000.00"), "idem-dup-2",
        List.of(new PaymentLifecycleService.BusinessTargetCmd("BILL", 2L, new BigDecimal("1000.00"))));

    // 1. P0-8: With V103 NOT NULL DEFAULT '' on provider_merchant_id, MySQL 8.4 uk_channel_trade MUST reject
    //    reusing the exact same channelTradeNo across two distinct orders even when merchantId is empty/null.
    var cb1 = lifecycle.handlePaymentCallback(
        "WECHAT", order1.paymentNo(), "WX-SHARED-TRADE-IT", new BigDecimal("1000.00"), "CNY", true, "sha-1");
    assertEquals("SUCCEEDED", cb1.get("result"));

    BusinessException dupTradeEx = assertThrows(BusinessException.class, () ->
        lifecycle.handlePaymentCallback(
            "WECHAT", order2.paymentNo(), "WX-SHARED-TRADE-IT", new BigDecimal("1000.00"), "CNY", true, "sha-2"));
    assertEquals("PAYMENT_PROVIDER_TRADE_CONFLICT", dupTradeEx.error().code());
    assertEquals("PAYING", lifecycle.getPaymentDetail(tenantId, order2.paymentNo()).status());

    // 2. P0-9: 12 concurrent refund requests of 600.00 on a 1000.00 paid order -> strictly 1 succeeds, 0 over-refunds.
    int threads = 12;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger refundWon = new AtomicInteger();
    AtomicInteger refundRejected = new AtomicInteger();
    AtomicInteger unexpected = new AtomicInteger();
    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      final int idx = i;
      futures.add(pool.submit(() -> {
        ready.countDown();
        try {
          go.await();
          lifecycle.createRefund(tenantId, order1.paymentNo(), new BigDecimal("600.00"), "race-" + idx);
          refundWon.incrementAndGet();
        } catch (BusinessException ex) {
          if ("OPTIMISTIC_LOCK_CONFLICT".equals(ex.error().code())
              || "REFUND_EXCEEDS_PAID".equals(ex.error().code())) {
            refundRejected.incrementAndGet();
          } else {
            unexpected.incrementAndGet();
          }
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

    assertEquals(0, unexpected.get(), "Zero unexpected SQL/system errors under 12-thread refund race");
    assertEquals(1, refundWon.get(), "Strictly 1 of 12 concurrent 600.00 refunds may win on a 1000.00 order");
    assertEquals(threads - 1, refundRejected.get());

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT COUNT(*), COALESCE(SUM(refund_amount), 0) FROM refund_order WHERE tenant_id = " + tenantId)) {
      assertTrue(rs.next());
      assertEquals(1, rs.getInt(1));
      assertEquals(0, new BigDecimal("600.00").compareTo(rs.getBigDecimal(2)));
    }
  }
}
