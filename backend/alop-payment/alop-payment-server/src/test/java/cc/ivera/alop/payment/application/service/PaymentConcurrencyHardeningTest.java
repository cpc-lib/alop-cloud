package cc.ivera.alop.payment.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.payment.infrastructure.payout.PayoutChannelPort;
import cc.ivera.alop.payment.infrastructure.persistence.mapper.WithdrawOrderMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

/**
 * Concurrency regression tests for P0-8, P0-9, P1-8, P1-9, P2-9 in alop-payment.
 */
class PaymentConcurrencyHardeningTest {

  private static JdbcDataSource createPaymentDs() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:pay_conc_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE payment_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, idempotency_key VARCHAR(128), version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, UNIQUE (tenant_id, idempotency_key))");
      st.execute("CREATE TABLE payment_business_relation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, expected_amount DECIMAL(18,2) NOT NULL)");
      st.execute("CREATE TABLE payment_attempt (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, attempt_no VARCHAR(64) NOT NULL, payment_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_method VARCHAR(64) NOT NULL, merchant_config_id BIGINT NOT NULL, provider_request_no VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, provider_merchant_id VARCHAR(64) NOT NULL DEFAULT '', channel_trade_no VARCHAR(128) NOT NULL, transaction_type VARCHAR(32) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, status VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL, raw_payload_hash VARCHAR(128), UNIQUE (channel, provider_merchant_id, channel_trade_no))");
      st.execute("CREATE TABLE payment_callback_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_no VARCHAR(64), body_hash VARCHAR(128) NOT NULL, signature_valid TINYINT NOT NULL, process_result VARCHAR(64) NOT NULL, received_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE integration_task (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, task_type VARCHAR(64) NOT NULL, business_type VARCHAR(32), business_id BIGINT, status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, last_error_code VARCHAR(128), last_error_message VARCHAR(1024), manual_required TINYINT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE refund_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, refund_no VARCHAR(64) NOT NULL, payment_order_id BIGINT NOT NULL, original_transaction_id BIGINT NOT NULL, refund_amount DECIMAL(18,2) NOT NULL, reason VARCHAR(512), status VARCHAR(32) NOT NULL, provider_refund_no VARCHAR(128), version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE refund_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, refund_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL DEFAULT '', merchant_config_id BIGINT NOT NULL DEFAULT 0, provider_refund_no VARCHAR(128) NOT NULL, amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL, UNIQUE (channel, merchant_config_id, provider_refund_no))");
      st.execute("CREATE TABLE tenant_payment_merchant (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, merchant_mode VARCHAR(32) NOT NULL, merchant_id VARCHAR(128) NOT NULL, app_id VARCHAR(128), credential_ref VARCHAR(512) NOT NULL, certificate_ref VARCHAR(512), status VARCHAR(32) NOT NULL, priority INT NOT NULL DEFAULT 100, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, created_by BIGINT, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0)");
    }
    return ds;
  }

  @Test
  void concurrentCreateRefundAllowsStrictlyOneWinnerAndUnknownBlocksOverRefund() throws Exception {
    JdbcDataSource ds = createPaymentDs();
    AtomicLong ids = new AtomicLong(1000L);
    Clock clock = Clock.fixed(Instant.parse("2026-12-30T00:00:00Z"), ZoneOffset.UTC);
    PaymentLifecycleService svc = new PaymentLifecycleService(ds, ids::incrementAndGet, clock);
    svc.createMerchant(10L, "WECHAT", "TENANT_MERCHANT", "mch-1", "wx-1",
        "secret://wx", null, Instant.parse("2026-01-01T00:00:00Z"), null, 1L);

    var order = svc.createPaymentIntent(
        10L, 300L, "WECHAT_MINI_PROGRAM", new BigDecimal("1000.00"), "idem-refund-race",
        List.of(new PaymentLifecycleService.BusinessTargetCmd("RECEIVABLE", 901L, new BigDecimal("1000.00"))));
    svc.handlePaymentCallback("WECHAT", order.paymentNo(), "WX-TRADE-RACE-1",
        new BigDecimal("1000.00"), "CNY", true, "hash-1");

    int threads = 12;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    AtomicInteger winners = new AtomicInteger();
    AtomicInteger conflicts = new AtomicInteger();
    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      final int idx = i;
      futures.add(pool.submit(() -> {
        try {
          start.await();
          svc.createRefund(10L, order.paymentNo(), new BigDecimal("1000.00"), "race-" + idx);
          winners.incrementAndGet();
        } catch (BusinessException ex) {
          conflicts.incrementAndGet();
        } catch (Exception ex) {
          throw new RuntimeException(ex);
        }
      }));
    }
    start.countDown();
    for (Future<?> f : futures) {
      f.get();
    }
    pool.shutdown();

    assertEquals(1, winners.get(), "Exactly one full refund must succeed");
    assertEquals(threads - 1, conflicts.get(), "All other concurrent refunds must be rejected");

    // Mark the winning refund UNKNOWN; subsequent refund must still be blocked
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.executeUpdate("UPDATE refund_order SET status = 'UNKNOWN'");
    }
    BusinessException blocked = assertThrows(BusinessException.class,
        () -> svc.createRefund(10L, order.paymentNo(), new BigDecimal("1.00"), "over-unknown"));
    assertEquals("REFUND_EXCEEDS_PAID", blocked.error().code());
  }

  @Test
  void concurrentCallbacksWithSameTradeNoOnTwoOrdersAllowStrictlyOneWinner() throws Exception {
    JdbcDataSource ds = createPaymentDs();
    AtomicLong ids = new AtomicLong(2000L);
    Clock clock = Clock.fixed(Instant.parse("2026-12-30T00:00:00Z"), ZoneOffset.UTC);
    PaymentLifecycleService svc = new PaymentLifecycleService(ds, ids::incrementAndGet, clock);
    svc.createMerchant(10L, "WECHAT", "TENANT_MERCHANT", "mch-1", "wx-1",
        "secret://wx", null, Instant.parse("2026-01-01T00:00:00Z"), null, 1L);

    var o1 = svc.createPaymentIntent(10L, 300L, "WECHAT_MINI_PROGRAM", new BigDecimal("500.00"), "idem-o1",
        List.of(new PaymentLifecycleService.BusinessTargetCmd("RECEIVABLE", 1L, new BigDecimal("500.00"))));
    var o2 = svc.createPaymentIntent(10L, 301L, "WECHAT_MINI_PROGRAM", new BigDecimal("500.00"), "idem-o2",
        List.of(new PaymentLifecycleService.BusinessTargetCmd("RECEIVABLE", 2L, new BigDecimal("500.00"))));

    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch start = new CountDownLatch(1);
    AtomicInteger ok = new AtomicInteger();
    AtomicInteger rejected = new AtomicInteger();
    Future<?> f1 = pool.submit(() -> {
      try {
        start.await();
        svc.handlePaymentCallback("WECHAT", o1.paymentNo(), "SHARED-TRADE-999",
            new BigDecimal("500.00"), "CNY", true, "h1");
        ok.incrementAndGet();
      } catch (BusinessException ex) {
        rejected.incrementAndGet();
      } catch (Exception ex) {
        throw new RuntimeException(ex);
      }
    });
    Future<?> f2 = pool.submit(() -> {
      try {
        start.await();
        svc.handlePaymentCallback("WECHAT", o2.paymentNo(), "SHARED-TRADE-999",
            new BigDecimal("500.00"), "CNY", true, "h2");
        ok.incrementAndGet();
      } catch (BusinessException ex) {
        rejected.incrementAndGet();
      } catch (Exception ex) {
        throw new RuntimeException(ex);
      }
    });
    start.countDown();
    f1.get();
    f2.get();
    pool.shutdown();

    assertEquals(1, ok.get());
    assertEquals(1, rejected.get());
  }

  @Test
  void withdrawUnexpectedRuntimeExceptionParksInUnknownAndGuardsStatusTransitions() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:wd_conc_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE withdraw_order ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, withdraw_no VARCHAR(64) NOT NULL, "
          + "applicant_user_id BIGINT NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, "
          + "channel VARCHAR(32) NOT NULL, merchant_mode VARCHAR(32) NOT NULL, credential_ref VARCHAR(256) NULL, "
          + "amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL DEFAULT 'CNY', "
          + "payee_name VARCHAR(64) NULL, payee_account_masked VARCHAR(128) NULL, payee_bank_name VARCHAR(128) NULL, "
          + "original_payment_no VARCHAR(64) NULL, status VARCHAR(32) NOT NULL, provider_bill_no VARCHAR(128) NULL, "
          + "fail_reason VARCHAR(512) NULL, reviewed_by BIGINT NULL, reviewed_at TIMESTAMP NULL, "
          + "finished_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, "
          + "UNIQUE (tenant_id, withdraw_no))");
    }
    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(WithdrawOrderMapper.class), List.of("mapper/WithdrawOrderMapper.xml"));
    Clock clock = Clock.fixed(Instant.parse("2026-12-30T00:00:00Z"), ZoneOffset.UTC);

    PayoutChannelPort flakyPort = new PayoutChannelPort() {
      @Override
      public String channel() {
        return "ALIPAY_TRANSFER";
      }

      @Override
      public PayoutResult submit(PayoutRequest request) {
        throw new IllegalStateException("socket read timeout after write");
      }

      @Override
      public PayoutResult queryStatus(String withdrawNo, String merchantMode, String credentialRef) {
        return new PayoutResult("SUCCEEDED", "ALI-RECON-1", null);
      }
    };

    WithdrawOrderService svc = new WithdrawOrderService(
        factory, new AtomicLong(5000L)::incrementAndGet, clock, List.of(flakyPort));
    var created = svc.createWithdrawRequest(10L, 100L, new WithdrawOrderService.CreateWithdrawCmd(
        "WD-TIMEOUT-1", "DEPOSIT_REFUND", 77L, "ALIPAY_TRANSFER", "TENANT_DIRECT", "cred-1",
        new BigDecimal("1000.00"), "CNY", "Alice", "alice@example.com", null, null));

    assertThrows(IllegalStateException.class,
        () -> svc.approveAndDispatch(10L, created.id(), created.version(), 200L, null));

    // Must be parked in UNKNOWN (never stranded in SUBMITTED) so blind retry & bank receipt are blocked
    var parked = svc.listAllWithdraws(10L, "UNKNOWN", 10);
    assertEquals(1, parked.size());
    assertEquals("UNKNOWN", parked.get(0).status());
    assertTrue(parked.get(0).version() >= 2);
    assertThrows(BusinessException.class,
        () -> svc.confirmBankReceipt(10L, parked.get(0).id(), parked.get(0).version(), 200L, "REC-1", "bypass"));

    // Reconcile resolves UNKNOWN -> SUCCEEDED cleanly
    assertEquals(1, svc.reconcileUnknownWithdrawsBatch(10));
    assertEquals("SUCCEEDED", svc.listAllWithdraws(10L, "SUCCEEDED", 10).get(0).status());
  }
}
