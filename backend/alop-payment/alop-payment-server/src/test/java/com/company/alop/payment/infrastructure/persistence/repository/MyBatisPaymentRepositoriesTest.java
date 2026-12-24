package com.company.alop.payment.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.payment.api.enums.MerchantMode;
import com.company.alop.payment.api.enums.MerchantStatus;
import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentMethod;
import com.company.alop.payment.api.enums.PaymentOrderStatus;
import com.company.alop.payment.api.enums.PaymentScene;
import com.company.alop.payment.api.enums.PaymentTransactionStatus;
import com.company.alop.payment.api.enums.RefundOrderStatus;
import com.company.alop.payment.api.enums.StatusSource;
import com.company.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import com.company.alop.payment.domain.model.MerchantIdentity;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.paymentattempt.PaymentAttempt;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.paymenttransaction.PaymentTransaction;
import com.company.alop.payment.domain.refund.RefundOrder;
import com.company.alop.payment.domain.refund.RefundTransaction;
import java.io.InputStream;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MyBatisPaymentRepositoriesTest {

  private static final long TENANT_A = 1001L;
  private static final long TENANT_B = 2002L;
  private static final Instant FIXED_NOW = Instant.parse("2026-12-23T05:00:00Z");
  private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

  private DataSource dataSource;
  private MyBatisPaymentOrderRepository orderRepository;
  private MyBatisPaymentTransactionRepository transactionRepository;
  private MyBatisRefundOrderRepository refundRepository;
  private MyBatisTenantPaymentMerchantRepository merchantRepository;

  @BeforeEach
  void setUp() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:payment_repo_" + UUID.randomUUID()
        + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
    ds.setUser("sa");
    ds.setPassword("");
    this.dataSource = ds;

    try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
      stmt.execute("""
          CREATE TABLE payment_order (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            payment_no VARCHAR(64) NOT NULL,
            customer_id BIGINT NOT NULL,
            payment_scene VARCHAR(32) NULL,
            channel VARCHAR(32) NOT NULL,
            currency CHAR(3) NOT NULL,
            amount DECIMAL(18,2) NOT NULL,
            subject VARCHAR(256) NULL,
            description VARCHAR(512) NULL,
            intent_hash CHAR(64) NULL,
            active_attempt_id BIGINT NULL,
            paid_transaction_id BIGINT NULL,
            status VARCHAR(32) NOT NULL,
            expire_at DATETIME(3) NULL,
            paid_at DATETIME(3) NULL,
            closed_at DATETIME(3) NULL,
            last_status_source VARCHAR(32) NULL,
            status_reason_code VARCHAR(64) NULL,
            provider_merchant_ref VARCHAR(128) NULL,
            idempotency_key VARCHAR(128) NULL,
            version INT NOT NULL DEFAULT 0,
            created_by BIGINT NULL,
            created_at DATETIME(3) NOT NULL,
            updated_at DATETIME(3) NOT NULL,
            UNIQUE (payment_no)
          )
          """);
      stmt.execute("""
          CREATE TABLE payment_attempt (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            attempt_no VARCHAR(64) NOT NULL,
            payment_order_id BIGINT NOT NULL,
            channel VARCHAR(32) NOT NULL,
            payment_method VARCHAR(64) NOT NULL,
            merchant_config_id BIGINT NOT NULL,
            provider_request_no VARCHAR(128) NOT NULL,
            provider_prepay_id VARCHAR(256) NULL,
            provider_status VARCHAR(64) NULL,
            status VARCHAR(32) NOT NULL,
            expire_at DATETIME(3) NULL,
            unknown_since DATETIME(3) NULL,
            last_query_at DATETIME(3) NULL,
            query_count INT NOT NULL DEFAULT 0,
            version INT NOT NULL DEFAULT 0,
            created_at DATETIME(3) NOT NULL,
            updated_at DATETIME(3) NOT NULL
          )
          """);
      stmt.execute("""
          CREATE TABLE payment_transaction (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            payment_order_id BIGINT NOT NULL,
            attempt_id BIGINT NULL,
            channel VARCHAR(32) NOT NULL,
            provider_merchant_id VARCHAR(128) NULL,
            provider_app_id VARCHAR(128) NULL,
            channel_trade_no VARCHAR(128) NOT NULL,
            provider_status VARCHAR(64) NULL,
            transaction_type VARCHAR(32) NOT NULL,
            amount DECIMAL(18,2) NOT NULL,
            channel_fee_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
            settlement_amount DECIMAL(18,2) NULL,
            currency CHAR(3) NOT NULL,
            payer_reference_hash VARCHAR(128) NULL,
            status VARCHAR(32) NOT NULL,
            occurred_at DATETIME(3) NOT NULL,
            success_at DATETIME(3) NULL,
            notify_at DATETIME(3) NULL,
            last_status_source VARCHAR(32) NULL,
            raw_payload_hash VARCHAR(128) NULL
          )
          """);
      stmt.execute("""
          CREATE TABLE refund_order (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            refund_no VARCHAR(64) NOT NULL,
            payment_order_id BIGINT NOT NULL,
            original_transaction_id BIGINT NOT NULL,
            refund_amount DECIMAL(18,2) NOT NULL,
            refund_reason_code VARCHAR(64) NULL,
            reason VARCHAR(512) NULL,
            refund_reservation_id VARCHAR(128) NULL,
            idempotency_key VARCHAR(128) NULL,
            workflow_instance_id VARCHAR(128) NULL,
            status VARCHAR(32) NOT NULL,
            provider_refund_no VARCHAR(128) NULL,
            unknown_since DATETIME(3) NULL,
            succeeded_at DATETIME(3) NULL,
            failed_at DATETIME(3) NULL,
            version INT NOT NULL DEFAULT 0,
            created_by BIGINT NULL,
            created_at DATETIME(3) NOT NULL,
            updated_by BIGINT NULL,
            updated_at DATETIME(3) NOT NULL,
            UNIQUE (refund_no)
          )
          """);
      stmt.execute("""
          CREATE TABLE refund_transaction (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            refund_order_id BIGINT NOT NULL,
            channel VARCHAR(32) NULL,
            merchant_config_id BIGINT NULL,
            provider_refund_no VARCHAR(128) NOT NULL,
            provider_status VARCHAR(64) NULL,
            amount DECIMAL(18,2) NOT NULL,
            status VARCHAR(32) NOT NULL,
            occurred_at DATETIME(3) NOT NULL,
            raw_payload_hash VARCHAR(128) NULL
          )
          """);
      stmt.execute("""
          CREATE TABLE tenant_payment_merchant (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            channel VARCHAR(32) NOT NULL,
            merchant_mode VARCHAR(32) NOT NULL,
            merchant_id VARCHAR(128) NOT NULL,
            app_id VARCHAR(128) NULL,
            credential_ref VARCHAR(512) NOT NULL,
            certificate_ref VARCHAR(512) NULL,
            callback_profile VARCHAR(128) NULL,
            status VARCHAR(32) NOT NULL,
            priority INT NOT NULL DEFAULT 100,
            effective_from DATETIME(3) NOT NULL,
            effective_to DATETIME(3) NULL,
            created_by BIGINT NULL,
            created_at DATETIME(3) NOT NULL,
            updated_by BIGINT NULL,
            updated_at DATETIME(3) NOT NULL,
            version INT NOT NULL DEFAULT 0
          )
          """);
    }

    SqlSessionFactory sessionFactory = buildSqlSessionFactory(dataSource);
    this.orderRepository = new MyBatisPaymentOrderRepository(sessionFactory, FIXED_CLOCK);
    this.transactionRepository = new MyBatisPaymentTransactionRepository(sessionFactory);
    this.refundRepository = new MyBatisRefundOrderRepository(sessionFactory);
    this.merchantRepository = new MyBatisTenantPaymentMerchantRepository(sessionFactory);
  }

  private static SqlSessionFactory buildSqlSessionFactory(DataSource dataSource) throws Exception {
    Environment environment = new Environment("test", new JdbcTransactionFactory(), dataSource);
    Configuration configuration = new Configuration(environment);
    String resource = "mapper/PaymentDomainMapper.xml";
    try (InputStream in = MyBatisPaymentRepositoriesTest.class.getClassLoader().getResourceAsStream(resource)) {
      if (in == null) {
        throw new IllegalStateException("Missing mapper XML on classpath: " + resource);
      }
      new XMLMapperBuilder(in, configuration, resource, configuration.getSqlFragments()).parse();
    }
    return new SqlSessionFactoryBuilder().build(configuration);
  }

  @Test
  void paymentOrder_saveFindTenantIsolationAndOptimisticCas() {
    Instant expireAt = FIXED_NOW.plusSeconds(1800);
    PaymentOrder order = PaymentOrder.create(
        101L, TENANT_A, "PAY-2026-0001", 88L,
        PaymentScene.RESERVATION_DEPOSIT, new Money(new BigDecimal("199.50"), "CNY"), expireAt);

    assertTrue(orderRepository.saveNew(order, PaymentChannel.WECHAT.name(), "idem-pay-1"));

    Optional<PaymentOrder> byId = orderRepository.findById(TENANT_A, 101L);
    assertTrue(byId.isPresent());
    assertEquals(101L, byId.get().id());
    assertEquals(TENANT_A, byId.get().tenantId());
    assertEquals("PAY-2026-0001", byId.get().paymentNo());
    assertEquals(88L, byId.get().customerId());
    assertEquals(PaymentScene.RESERVATION_DEPOSIT, byId.get().paymentScene());
    assertEquals(new BigDecimal("199.50"), byId.get().amount().amount());
    assertEquals("CNY", byId.get().amount().currency());
    assertEquals(PaymentOrderStatus.CREATED, byId.get().status());
    assertEquals(expireAt, byId.get().expireAt());

    // Tenant isolation
    assertTrue(orderRepository.findById(TENANT_B, 101L).isEmpty());
    assertTrue(orderRepository.findByTenantAndPaymentNo(TENANT_B, "PAY-2026-0001").isEmpty());

    // Global lookup for webhook routing
    Optional<PaymentOrder> global = orderRepository.findByPaymentNoGlobally("PAY-2026-0001");
    assertTrue(global.isPresent());
    assertEquals(TENANT_A, global.get().tenantId());

    // Advance order to PAYING -> SUCCESS via domain state machine
    PaymentOrder payingOrder = PaymentOrder.create(
        101L, TENANT_A, "PAY-2026-0001", 88L,
        PaymentScene.RESERVATION_DEPOSIT, new Money(new BigDecimal("199.50"), "CNY"), expireAt);
    PaymentAttempt freshAttempt = PaymentAttempt.initiated(
        501L, TENANT_A, "PAY-2026-0001", PaymentChannel.WECHAT, PaymentMethod.WECHAT_JSAPI,
        701L, "secret://mch/1", "REQ-1", expireAt);
    payingOrder.startAttempt(freshAttempt);

    // Wrong tenant cannot update
    PaymentOrder wrongTenantOrder = PaymentOrder.rehydrate(
        101L, TENANT_B, "PAY-2026-0001", 88L,
        PaymentScene.RESERVATION_DEPOSIT, new Money(new BigDecimal("199.50"), "CNY"),
        expireAt, PaymentOrderStatus.CLOSED, null);
    assertFalse(orderRepository.updateStatusWithVersion(wrongTenantOrder, 0));

    // CAS update 0 -> 1 succeeds
    assertTrue(orderRepository.updateStatusWithVersion(payingOrder, 0));
    // Stale CAS update with expectedVersion=0 fails
    assertFalse(orderRepository.updateStatusWithVersion(payingOrder, 0));

    // Complete order -> SUCCESS at expectedVersion=1
    freshAttempt.providerPrepayCreated();
    freshAttempt.clientLaunched();
    PaymentTransaction tx = new PaymentTransaction(
        901L, TENANT_A, 101L, 501L, PaymentChannel.WECHAT, "mch_001", "app_001",
        "WX-TRADE-001", new Money(new BigDecimal("199.50"), "CNY"),
        PaymentTransactionStatus.SUCCESS, FIXED_NOW.plusSeconds(30), StatusSource.CALLBACK);
    payingOrder.succeed(tx, false);

    assertTrue(orderRepository.updateStatusWithVersion(payingOrder, 1));
    assertFalse(orderRepository.updateStatusWithVersion(payingOrder, 1));

    PaymentOrder reloaded = orderRepository.findById(TENANT_A, 101L).orElseThrow();
    assertEquals(PaymentOrderStatus.SUCCESS, reloaded.status());
    assertEquals(FIXED_NOW.plusSeconds(30), reloaded.paidAt());
  }

  @Test
  void paymentOrder_findUnknownOrdersViaAttemptStatus() throws Exception {
    PaymentOrder order = PaymentOrder.create(
        102L, TENANT_A, "PAY-2026-0002", 89L,
        PaymentScene.RECEIVABLE_PAYMENT, new Money(new BigDecimal("50.00"), "CNY"),
        FIXED_NOW.plusSeconds(900));
    assertTrue(orderRepository.saveNew(order, PaymentChannel.ALIPAY.name(), "idem-pay-2"));

    try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
      stmt.execute("""
          INSERT INTO payment_attempt (
            id, tenant_id, attempt_no, payment_order_id, channel, payment_method,
            merchant_config_id, provider_request_no, status, expire_at, unknown_since,
            version, created_at, updated_at
          ) VALUES (
            601, 1001, 'ATT-1', 102, 'ALIPAY', 'WAP',
            701, 'REQ-601', 'UNKNOWN', TIMESTAMP '2026-12-23 05:15:00',
            TIMESTAMP '2026-12-23 05:00:00', 0,
            TIMESTAMP '2026-12-23 04:59:00', TIMESTAMP '2026-12-23 05:00:00'
          )
          """);
    }

    List<PaymentOrder> unknown = orderRepository.findUnknownOrders(10);
    assertEquals(1, unknown.size());
    assertEquals("PAY-2026-0002", unknown.get(0).paymentNo());
    assertEquals(TENANT_A, unknown.get(0).tenantId());
  }

  @Test
  void paymentTransaction_saveFindListLatestAndTenantIsolation() {
    PaymentTransaction tx1 = new PaymentTransaction(
        301L, TENANT_A, 101L, 501L, PaymentChannel.WECHAT, "mch_wx_1", "wx_app_1",
        "TRADE-001", new Money(new BigDecimal("120.25"), "CNY"),
        PaymentTransactionStatus.SUCCESS, FIXED_NOW.minusSeconds(60), StatusSource.CALLBACK);
    PaymentTransaction tx2 = new PaymentTransaction(
        302L, TENANT_A, 101L, 502L, PaymentChannel.WECHAT, "mch_wx_1", "wx_app_1",
        "TRADE-002", new Money(new BigDecimal("80.00"), "CNY"),
        PaymentTransactionStatus.SUCCESS, FIXED_NOW, StatusSource.QUERY);

    assertTrue(transactionRepository.save(tx1, "hash-1"));
    assertTrue(transactionRepository.save(tx2, "hash-2"));

    PaymentTransaction found = transactionRepository
        .findByProviderTradeNo(PaymentChannel.WECHAT, "TRADE-001").orElseThrow();
    assertEquals(301L, found.id());
    assertEquals(TENANT_A, found.tenantId());
    assertEquals(101L, found.paymentOrderId());
    assertEquals(501L, found.attemptId());
    assertEquals("mch_wx_1", found.providerMerchantId());
    assertEquals("wx_app_1", found.providerAppId());
    assertEquals(new BigDecimal("120.25"), found.amount().amount());
    assertEquals("CNY", found.amount().currency());
    assertEquals(FIXED_NOW.minusSeconds(60), found.occurredAt());
    assertEquals(StatusSource.CALLBACK, found.statusSource());

    assertEquals(2, transactionRepository.listByOrder(TENANT_A, 101L).size());
    assertTrue(transactionRepository.listByOrder(TENANT_B, 101L).isEmpty());

    assertEquals(Optional.of(302L), transactionRepository.findLatestSucceededTransactionId(TENANT_A, 101L));
    assertTrue(transactionRepository.findLatestSucceededTransactionId(TENANT_B, 101L).isEmpty());
  }

  @Test
  void refundOrder_saveFindSumUnknownCasAndTransaction() {
    PaymentOrder order = PaymentOrder.create(
        101L, TENANT_A, "PAY-2026-0001", 88L,
        PaymentScene.RECEIVABLE_PAYMENT, new Money(new BigDecimal("200.00"), "USD"),
        FIXED_NOW.plusSeconds(1800));
    assertTrue(orderRepository.saveNew(order, PaymentChannel.WECHAT.name(), "idem-pay-usd"));

    RefundOrder r1 = RefundOrder.draft(
        TENANT_A, 401L, 101L, new Money(new BigDecimal("40.00"), "USD"), "Partial refund");
    r1.submit("RESV-1", false);
    r1.sendToProvider();
    assertTrue(refundRepository.saveNew(r1, "REF-2026-0001", 301L));

    RefundOrder r2 = RefundOrder.draft(
        TENANT_A, 402L, 101L, new Money(new BigDecimal("25.50"), "USD"), "Unknown refund");
    r2.submit("RESV-2", false);
    r2.sendToProvider();
    r2.providerUnknown(FIXED_NOW.minusSeconds(120));
    assertTrue(refundRepository.saveNew(r2, "REF-2026-0002", 301L));

    RefundOrder found = refundRepository.findByTenantAndRefundNo(TENANT_A, "REF-2026-0001").orElseThrow();
    assertEquals(401L, found.id());
    assertEquals(101L, found.paymentOrderId());
    assertEquals(new BigDecimal("40.00"), found.amount().amount());
    assertEquals("USD", found.amount().currency());
    assertEquals("Partial refund", found.reason());
    assertEquals(RefundOrderStatus.PROCESSING, found.status());
    assertEquals("RESV-1", found.refundReservationId());

    // Tenant isolation
    assertTrue(refundRepository.findByTenantAndRefundNo(TENANT_B, "REF-2026-0001").isEmpty());
    assertTrue(refundRepository.findByRefundNoGlobally("REF-2026-0001").isPresent());

    // Active refund sum
    assertEquals(0, new BigDecimal("65.50").compareTo(refundRepository.sumActiveRefundAmount(TENANT_A, 101L)));
    assertEquals(0, BigDecimal.ZERO.compareTo(refundRepository.sumActiveRefundAmount(TENANT_B, 101L)));

    // Unknown refunds
    List<RefundOrder> unknown = refundRepository.findUnknownRefunds(10);
    assertEquals(1, unknown.size());
    assertEquals(402L, unknown.get(0).id());
    assertEquals(RefundOrderStatus.UNKNOWN, unknown.get(0).status());
    assertEquals(FIXED_NOW.minusSeconds(120), unknown.get(0).unknownSince());

    // Optimistic CAS: markSucceeded
    assertFalse(refundRepository.markSucceeded(
        RefundOrder.draft(TENANT_B, 401L, 101L, r1.amount(), r1.reason()), "PROV-REF-1", 0));
    assertTrue(refundRepository.markSucceeded(r1, "PROV-REF-1", 0));
    assertFalse(refundRepository.markSucceeded(r1, "PROV-REF-1", 0));

    // Optimistic CAS: markUnknownFailed (only UNKNOWN allowed)
    assertFalse(refundRepository.markUnknownFailed(TENANT_A, 401L, 1));
    assertFalse(refundRepository.markUnknownFailed(TENANT_B, 402L, 0));
    assertTrue(refundRepository.markUnknownFailed(TENANT_A, 402L, 0));
    assertFalse(refundRepository.markUnknownFailed(TENANT_A, 402L, 0));

    // Failed refund is excluded from active refund sum
    assertEquals(0, new BigDecimal("40.00").compareTo(refundRepository.sumActiveRefundAmount(TENANT_A, 101L)));

    // Refund transaction
    RefundTransaction rtx = new RefundTransaction(
        801L, TENANT_A, 401L, PaymentChannel.WECHAT, 701L,
        "PROV-REF-1", new Money(new BigDecimal("40.00"), "USD"), FIXED_NOW);
    assertTrue(refundRepository.saveRefundTransaction(rtx));
  }

  @Test
  void merchant_saveFindActiveAndTenantIsolation() {
    TenantPaymentMerchant active = new TenantPaymentMerchant(
        701L, TENANT_A, PaymentChannel.ALIPAY, MerchantMode.TENANT_MERCHANT,
        new MerchantIdentity("2088123456", "20210001"), "secret://alipay/tenantA",
        MerchantStatus.ACTIVE, FIXED_NOW.minusSeconds(3600), FIXED_NOW.plusSeconds(3600));
    TenantPaymentMerchant expired = new TenantPaymentMerchant(
        702L, TENANT_A, PaymentChannel.WECHAT, MerchantMode.PLATFORM_MERCHANT,
        new MerchantIdentity("1900000001", "wx0001"), "secret://wechat/expired",
        MerchantStatus.ACTIVE, FIXED_NOW.minusSeconds(7200), FIXED_NOW.minusSeconds(60));

    assertTrue(merchantRepository.saveNew(active, "cert://alipay/tenantA", 1L));
    assertTrue(merchantRepository.saveNew(expired, null, 1L));

    List<TenantPaymentMerchant> tenantAMerchants = merchantRepository.listByTenant(TENANT_A);
    assertEquals(2, tenantAMerchants.size());
    assertTrue(merchantRepository.listByTenant(TENANT_B).isEmpty());

    TenantPaymentMerchant byId = merchantRepository.findByTenantAndId(TENANT_A, 701L).orElseThrow();
    assertEquals(PaymentChannel.ALIPAY, byId.channel());
    assertEquals(MerchantMode.TENANT_MERCHANT, byId.merchantMode());
    assertEquals("2088123456", byId.identity().merchantId());
    assertEquals("20210001", byId.identity().appId());
    assertEquals("secret://alipay/tenantA", byId.credentialRef());
    assertEquals(MerchantStatus.ACTIVE, byId.status());
    assertEquals(FIXED_NOW.minusSeconds(3600), byId.effectiveFrom());
    assertEquals(FIXED_NOW.plusSeconds(3600), byId.effectiveTo());

    assertTrue(merchantRepository.findByTenantAndId(TENANT_B, 701L).isEmpty());
    assertTrue(merchantRepository.findActiveMerchant(TENANT_A, PaymentChannel.ALIPAY, FIXED_NOW).isPresent());
    assertTrue(merchantRepository.findActiveMerchant(TENANT_A, PaymentChannel.WECHAT, FIXED_NOW).isEmpty());
    assertTrue(merchantRepository.findActiveMerchant(TENANT_B, PaymentChannel.ALIPAY, FIXED_NOW).isEmpty());
  }
}
