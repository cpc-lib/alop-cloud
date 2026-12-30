package cc.ivera.alop.payment.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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

class PaymentCallbackInvariantTest {

  @Test
  void rejectsMerchantMismatchAndDoesNotMutateOrder() throws Exception {
    PaymentLifecycleService service = newService();
    var order = createOrder(service, "idem-merchant");

    BusinessException error = assertThrows(BusinessException.class, () -> service.handlePaymentCallback(
        "WECHAT", order.paymentNo(), "trade-merchant", new BigDecimal("100.00"), "CNY",
        true, "body-merchant", "merchant-other", "app-a"));

    assertEquals("PAYMENT_MERCHANT_MISMATCH", error.error().code());
    assertEquals("PAYING", service.getPaymentDetail(7L, order.paymentNo()).status());
  }

  @Test
  void rejectsSameProviderTradeNumberForAnotherOrder() throws Exception {
    PaymentLifecycleService service = newService();
    var first = createOrder(service, "idem-trade-1");
    var second = createOrder(service, "idem-trade-2");
    service.handlePaymentCallback("WECHAT", first.paymentNo(), "trade-shared",
        new BigDecimal("100.00"), "CNY", true, "body-1");

    BusinessException error = assertThrows(BusinessException.class, () -> service.handlePaymentCallback(
        "WECHAT", second.paymentNo(), "trade-shared", new BigDecimal("100.00"), "CNY",
        true, "body-2"));
    assertEquals("PAYMENT_PROVIDER_TRADE_CONFLICT", error.error().code());
  }

  @Test
  void verifiedCallbackCanRecordLateSuccessAfterLocalClose() throws Exception {
    PaymentLifecycleService service = newService();
    var order = createOrder(service, "idem-late");
    service.closePayment(7L, order.paymentNo());

    assertEquals("SUCCEEDED", service.handlePaymentCallback(
        "WECHAT", order.paymentNo(), "trade-late", new BigDecimal("100.00"), "CNY",
        true, "body-late").get("result"));
    assertEquals("SUCCESS", service.getPaymentDetail(7L, order.paymentNo()).status());
  }

  private static PaymentLifecycleService.PaymentOrderDetailView createOrder(
      PaymentLifecycleService service, String idempotencyKey) throws Exception {
    return service.createPaymentIntent(
        7L, 99L, "WECHAT_MINI_PROGRAM", new BigDecimal("100.00"), idempotencyKey,
        List.of(new PaymentLifecycleService.BusinessTargetCmd("RECEIVABLE", 1L, new BigDecimal("100.00"))));
  }

  private static PaymentLifecycleService newService() throws Exception {
    JdbcDataSource dataSource = new JdbcDataSource();
    dataSource.setURL("jdbc:h2:mem:pay_callback_invariant_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
      statement.execute("CREATE TABLE payment_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, idempotency_key VARCHAR(128), version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      statement.execute("CREATE TABLE payment_business_relation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, expected_amount DECIMAL(18,2) NOT NULL)");
      statement.execute("CREATE TABLE payment_attempt (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, attempt_no VARCHAR(64) NOT NULL, payment_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_method VARCHAR(64) NOT NULL, merchant_config_id BIGINT NOT NULL, provider_request_no VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      statement.execute("CREATE TABLE payment_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, provider_merchant_id VARCHAR(64) NOT NULL DEFAULT '', channel_trade_no VARCHAR(128) NOT NULL, transaction_type VARCHAR(32) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, status VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL, raw_payload_hash VARCHAR(128), UNIQUE (channel, provider_merchant_id, channel_trade_no))");
      statement.execute("CREATE TABLE payment_callback_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_no VARCHAR(64), body_hash VARCHAR(128) NOT NULL, signature_valid TINYINT NOT NULL, process_result VARCHAR(64) NOT NULL, received_at TIMESTAMP NOT NULL)");
      statement.execute("CREATE TABLE integration_task (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, task_type VARCHAR(64) NOT NULL, business_type VARCHAR(32), business_id BIGINT, status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, last_error_code VARCHAR(128), last_error_message VARCHAR(1024), manual_required TINYINT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      statement.execute("CREATE TABLE tenant_payment_merchant (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, merchant_mode VARCHAR(32) NOT NULL, merchant_id VARCHAR(128) NOT NULL, app_id VARCHAR(128), credential_ref VARCHAR(512) NOT NULL, certificate_ref VARCHAR(512), status VARCHAR(32) NOT NULL, priority INT NOT NULL DEFAULT 100, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, created_by BIGINT, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0)");
    }
    PaymentLifecycleService service = new PaymentLifecycleService(
        dataSource, new AtomicLong(1000L)::incrementAndGet, Clock.fixed(
            Instant.parse("2026-01-01T00:00:00Z"), java.time.ZoneOffset.UTC));
    service.createMerchant(7L, "WECHAT", "TENANT_MERCHANT", "merchant-a", "app-a",
        "secret://merchant-a", null, Instant.parse("2025-01-01T00:00:00Z"), null, 1L);
    return service;
  }
}
