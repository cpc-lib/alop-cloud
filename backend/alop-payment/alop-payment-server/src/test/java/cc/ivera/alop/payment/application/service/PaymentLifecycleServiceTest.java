package cc.ivera.alop.payment.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class PaymentLifecycleServiceTest {

  @Test
  void coversIntentsAttemptsCallbacksRefundsCloseAndMaskedMerchants() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:paylc_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE payment_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, idempotency_key VARCHAR(128), version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_business_relation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, expected_amount DECIMAL(18,2) NOT NULL)");
      st.execute("CREATE TABLE payment_attempt (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, attempt_no VARCHAR(64) NOT NULL, payment_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_method VARCHAR(64) NOT NULL, merchant_config_id BIGINT NOT NULL, provider_request_no VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, provider_merchant_id VARCHAR(64) NOT NULL DEFAULT '', channel_trade_no VARCHAR(128) NOT NULL, transaction_type VARCHAR(32) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, status VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL, raw_payload_hash VARCHAR(128), UNIQUE (channel, provider_merchant_id, channel_trade_no))");
      st.execute("CREATE TABLE payment_callback_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_no VARCHAR(64), body_hash VARCHAR(128) NOT NULL, signature_valid TINYINT NOT NULL, process_result VARCHAR(64) NOT NULL, received_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE integration_task (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, task_type VARCHAR(64) NOT NULL, business_type VARCHAR(32) NULL, business_id BIGINT NULL, event_id VARCHAR(64) NULL, trace_id VARCHAR(128) NULL, status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, last_error_code VARCHAR(128) NULL, last_error_message VARCHAR(1024) NULL, owner_user_id BIGINT NULL, manual_required TINYINT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE refund_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, refund_no VARCHAR(64) NOT NULL, payment_order_id BIGINT NOT NULL, original_transaction_id BIGINT NOT NULL, refund_amount DECIMAL(18,2) NOT NULL, reason VARCHAR(512), status VARCHAR(32) NOT NULL, provider_refund_no VARCHAR(128), version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE refund_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, refund_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL DEFAULT '', merchant_config_id BIGINT NOT NULL DEFAULT 0, provider_refund_no VARCHAR(128) NOT NULL, amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL, UNIQUE (channel, merchant_config_id, provider_refund_no))");
      st.execute("CREATE TABLE tenant_payment_merchant (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, merchant_mode VARCHAR(32) NOT NULL, merchant_id VARCHAR(128) NOT NULL, app_id VARCHAR(128), credential_ref VARCHAR(512) NOT NULL, certificate_ref VARCHAR(512), status VARCHAR(32) NOT NULL, priority INT NOT NULL DEFAULT 100, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, created_by BIGINT, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot JSON NULL, after_snapshot JSON NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
    }

    AtomicLong ids = new AtomicLong(1000L);
    PaymentLifecycleService service = new PaymentLifecycleService(
        ds, ids::incrementAndGet, Clock.systemUTC(), null, null, new JdbcAuditLogWriter(ids::incrementAndGet));

    // 1. Merchant config masking
    PaymentLifecycleService.PaymentMerchantView m = service.createMerchant(
        10L, "WECHAT", "TENANT_MERCHANT", "1600001234", "wx123", "secret://wx/key", null,
        Instant.parse("2026-01-01T00:00:00Z"), null, 1L);
    assertEquals("****1234", m.merchantIdMasked());
    assertEquals(1, service.listMerchants(10L).size());

    // 2. Payment intent + retry attempt + callback + transactions + refund
    PaymentLifecycleService.PaymentOrderDetailView intent = service.createPaymentIntent(
        10L, 300L, "WECHAT_MINI_PROGRAM", new BigDecimal("1000.00"), "idem-app-1",
        List.of(new PaymentLifecycleService.BusinessTargetCmd("RECEIVABLE", 801L, new BigDecimal("1000.00"))));
    assertEquals("PAYING", intent.status());
    assertThrows(BusinessException.class,
        () -> service.createPaymentAttempt(10L, intent.paymentNo(), "ALIPAY_APP"));
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.executeUpdate("UPDATE payment_attempt SET status = 'FAILED' WHERE payment_order_id = "
          + "(SELECT id FROM payment_order WHERE payment_no = '" + intent.paymentNo() + "')");
    }
    assertEquals("ALIPAY", service.createPaymentAttempt(10L, intent.paymentNo(), "ALIPAY_APP").channel());

    assertThrows(BusinessException.class, () -> service.handlePaymentCallback(
        "ALIPAY", intent.paymentNo(), "ALI-1", new BigDecimal("1000.00"), "CNY", false, "h0"));
    // P0 regression: amount mismatch and currency mismatch must fail without advancing order
    BusinessException amtErr = assertThrows(BusinessException.class, () -> service.handlePaymentCallback(
        "ALIPAY", intent.paymentNo(), "ALI-LOW", new BigDecimal("0.01"), "CNY", true, "hlow"));
    assertEquals("PAYMENT_AMOUNT_MISMATCH", amtErr.error().code());
    BusinessException curErr = assertThrows(BusinessException.class, () -> service.handlePaymentCallback(
        "ALIPAY", intent.paymentNo(), "ALI-USD", new BigDecimal("1000.00"), "USD", true, "husd"));
    assertEquals("PAYMENT_CURRENCY_MISMATCH", curErr.error().code());
    assertEquals("SUCCEEDED", service.handlePaymentCallback(
        "ALIPAY", intent.paymentNo(), "ALI-1", new BigDecimal("1000.00"), "CNY", true, "h1").get("result"));
    assertEquals(1, service.listTransactions(10L, intent.paymentNo()).size());

    PaymentLifecycleService.RefundOrderView refund = service.createRefund(
        10L, intent.paymentNo(), new BigDecimal("400.00"), "partial overcharge");
    BusinessException refAmtErr = assertThrows(BusinessException.class, () -> service.handleRefundCallback(
        "ALIPAY", refund.refundNo(), "PREF-BAD", new BigDecimal("1.00"), true, "rhbad"));
    assertEquals("PAYMENT_AMOUNT_MISMATCH", refAmtErr.error().code());
    assertEquals("SUCCESS", service.handleRefundCallback(
        "ALIPAY", refund.refundNo(), "PREF-1", new BigDecimal("400.00"), true, "rh1").get("result"));
    assertEquals("SUCCESS", service.getRefund(10L, refund.refundNo()).status());

    // 3. Unpaid order close
    PaymentLifecycleService.PaymentOrderDetailView unpaid = service.createPaymentIntent(
        10L, 300L, "WECHAT_NATIVE", new BigDecimal("500.00"), "idem-app-2",
        List.of(new PaymentLifecycleService.BusinessTargetCmd("RECEIVABLE", 802L, new BigDecimal("500.00"))));
    assertEquals("CLOSED", service.closePayment(10L, unpaid.paymentNo()).status());

    // Verify all 3 mismatch rejections queued manual reconciliation integration_tasks
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery(
             "SELECT COUNT(*) FROM integration_task WHERE tenant_id = 10 "
                 + "AND task_type = 'PAYMENT_CALLBACK_MISMATCH' AND manual_required = 1 AND status = 'OPEN'")) {
      rs.next();
      assertEquals(3, rs.getInt(1));
    }
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery(
             "SELECT COUNT(*) FROM audit_log WHERE tenant_id = 10 "
                 + "AND business_type = 'REFUND_ORDER' AND action IN ('REFUND_CREATED', 'REFUND_SUCCEEDED')")) {
      rs.next();
      assertEquals(2, rs.getInt(1));
    }

    // Verify full payment.payment.succeeded.v1 schema payload emitted via Outbox
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload VARCHAR(4096) NOT NULL, status VARCHAR(16) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, published_at TIMESTAMP NULL)");
    }
    var factory = cc.ivera.alop.framework.common.messaging.InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    var provider = (cc.ivera.alop.framework.common.messaging.InternalEventContext.Provider) factory.invoke(null, "alop-payment");
    PaymentLifecycleService outboxSvc = new PaymentLifecycleService(
        ds, new AtomicLong(5000L)::incrementAndGet, Clock.systemUTC(),
        new cc.ivera.alop.framework.outbox.JdbcOutboxStore(), provider);
    PaymentLifecycleService.PaymentOrderDetailView o2 = outboxSvc.createPaymentIntent(
        10L, 301L, "WECHAT_MINI_PROGRAM", new BigDecimal("777.00"), "idem-outbox-1",
        List.of(new PaymentLifecycleService.BusinessTargetCmd("RECEIVABLE", 901L, new BigDecimal("777.00"))));
    assertEquals("SUCCEEDED", outboxSvc.handlePaymentCallback(
        "WECHAT", o2.paymentNo(), "WX-FULL-1", new BigDecimal("777.00"), "CNY", true, "hfull").get("result"));
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery("SELECT event_type, payload FROM mq_outbox WHERE tenant_id = 10")) {
      assertEquals(true, rs.next());
      assertEquals("payment.payment.succeeded.v1", rs.getString(1));
      String p = rs.getString(2);
      for (String required : List.of(
          "\"attemptId\":", "\"attemptNo\":", "\"paymentMethod\":\"WECHAT_MINI_PROGRAM\"",
          "\"providerMerchantId\":\"1600001234\"", "\"providerAppId\":\"wx123\"",
          "\"businessRelations\":[{\"businessType\":\"RECEIVABLE\",\"businessId\":901,\"expectedAmount\":\"777.00\"}]")) {
        assertEquals(true, p.contains(required), "Missing field in payload: " + required + " payload=" + p);
      }
    }

    // Verify UNKNOWN payment/refund reconciliation never forces success and reconciles verified outcomes via CAS
    PaymentLifecycleService.PaymentOrderDetailView u1 = outboxSvc.createPaymentIntent(
        10L, 302L, "WECHAT_NATIVE", new BigDecimal("200.00"), "idem-unk-1",
        List.of(new PaymentLifecycleService.BusinessTargetCmd("RECEIVABLE", 902L, new BigDecimal("200.00"))));
    PaymentLifecycleService.PaymentOrderDetailView u2 = outboxSvc.createPaymentIntent(
        10L, 302L, "WECHAT_NATIVE", new BigDecimal("300.00"), "idem-unk-2",
        List.of(new PaymentLifecycleService.BusinessTargetCmd("RECEIVABLE", 903L, new BigDecimal("300.00"))));
    PaymentLifecycleService.PaymentOrderDetailView u3 = outboxSvc.createPaymentIntent(
        10L, 302L, "WECHAT_NATIVE", new BigDecimal("400.00"), "idem-unk-3",
        List.of(new PaymentLifecycleService.BusinessTargetCmd("RECEIVABLE", 904L, new BigDecimal("400.00"))));
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("UPDATE payment_order SET status = 'UNKNOWN' WHERE payment_no IN ('"
          + u1.paymentNo() + "','" + u2.paymentNo() + "','" + u3.paymentNo() + "')");
    }
    assertEquals(0, outboxSvc.reconcileUnknownPayments(PaymentProviderQueryPort.unknownOnly(), 10));
    PaymentProviderQueryPort mockPort = new PaymentProviderQueryPort() {
      @Override
      public QueryResult queryPayment(long tenantId, String channel, String paymentNo) {
        if (paymentNo.equals(u1.paymentNo())) {
          return new QueryResult("SUCCEEDED", "WX-UNK-OK", new BigDecimal("200.00"), "CNY");
        }
        if (paymentNo.equals(u2.paymentNo())) {
          return new QueryResult("FAILED", null, null, null);
        }
        return QueryResult.unknown();
      }
      @Override
      public QueryResult queryRefund(long tenantId, String channel, String refundNo) {
        return new QueryResult("FAILED", null, null, null);
      }
    };
    assertEquals(2, outboxSvc.reconcileUnknownPayments(mockPort, 10));
    assertEquals("SUCCEEDED", outboxSvc.getPaymentDetail(10L, u1.paymentNo()).status());
    assertEquals("CLOSED", outboxSvc.getPaymentDetail(10L, u2.paymentNo()).status());
    assertEquals("UNKNOWN", outboxSvc.getPaymentDetail(10L, u3.paymentNo()).status());

    PaymentLifecycleService.RefundOrderView uRef = outboxSvc.createRefund(
        10L, u1.paymentNo(), new BigDecimal("50.00"), "test unknown refund");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("UPDATE refund_order SET status = 'UNKNOWN' WHERE refund_no = '" + uRef.refundNo() + "'");
    }
    assertEquals(0, outboxSvc.reconcileUnknownRefunds(PaymentProviderQueryPort.unknownOnly(), 10));
    assertEquals(1, outboxSvc.reconcileUnknownRefunds(mockPort, 10));
    assertEquals("FAILED", outboxSvc.getRefund(10L, uRef.refundNo()).status());
  }
}
