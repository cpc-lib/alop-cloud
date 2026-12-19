package com.company.alop.payment.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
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
      st.execute("CREATE TABLE payment_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, channel_trade_no VARCHAR(128) NOT NULL, transaction_type VARCHAR(32) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, status VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL, raw_payload_hash VARCHAR(128))");
      st.execute("CREATE TABLE payment_callback_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_no VARCHAR(64), body_hash VARCHAR(128) NOT NULL, signature_valid TINYINT NOT NULL, process_result VARCHAR(64) NOT NULL, received_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE integration_task (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, task_type VARCHAR(64) NOT NULL, business_type VARCHAR(32) NULL, business_id BIGINT NULL, event_id VARCHAR(64) NULL, trace_id VARCHAR(128) NULL, status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, last_error_code VARCHAR(128) NULL, last_error_message VARCHAR(1024) NULL, owner_user_id BIGINT NULL, manual_required TINYINT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE refund_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, refund_no VARCHAR(64) NOT NULL, payment_order_id BIGINT NOT NULL, original_transaction_id BIGINT NOT NULL, refund_amount DECIMAL(18,2) NOT NULL, reason VARCHAR(512), status VARCHAR(32) NOT NULL, provider_refund_no VARCHAR(128), version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE refund_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, refund_order_id BIGINT NOT NULL, provider_refund_no VARCHAR(128) NOT NULL, amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE tenant_payment_merchant (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, merchant_mode VARCHAR(32) NOT NULL, merchant_id VARCHAR(128) NOT NULL, app_id VARCHAR(128), credential_ref VARCHAR(512) NOT NULL, certificate_ref VARCHAR(512), status VARCHAR(32) NOT NULL, priority INT NOT NULL DEFAULT 100, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, created_by BIGINT, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0)");
    }

    PaymentLifecycleService service = new PaymentLifecycleService(
        ds, new AtomicLong(1000L)::incrementAndGet, Clock.systemUTC());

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
  }
}
