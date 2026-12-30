package cc.ivera.alop.payment.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class PaymentServiceTest {

  @Test
  void rejectsInvalidSignatureAndHandlesIdempotentCallback() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:pay_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE payment_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, idempotency_key VARCHAR(128), version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, provider_merchant_id VARCHAR(64) NOT NULL DEFAULT '', channel_trade_no VARCHAR(128) NOT NULL, transaction_type VARCHAR(32) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, status VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL, raw_payload_hash VARCHAR(128), UNIQUE (channel, provider_merchant_id, channel_trade_no))");
      st.execute("CREATE TABLE payment_callback_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_no VARCHAR(64), body_hash VARCHAR(128) NOT NULL, signature_valid TINYINT NOT NULL, process_result VARCHAR(64) NOT NULL, received_at TIMESTAMP NOT NULL)");
    }

    PaymentService service = new PaymentService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    service.createOrder(10L, "PAY-001", 300L, "WECHAT", "CNY", new BigDecimal("9500.00"), "idem-1");

    assertThrows(BusinessException.class, () -> service.processCallback(
        10L, "PAY-001", "WECHAT", "WX-999", new BigDecimal("9500.00"), "CNY", false, "hash1"));
    assertEquals("PENDING", service.findByPaymentNo(10L, "PAY-001").orElseThrow().status());

    // P0 regression: amount/currency mismatch must be rejected
    assertEquals("PAYMENT_AMOUNT_MISMATCH", assertThrows(BusinessException.class, () -> service.processCallback(
        10L, "PAY-001", "WECHAT", "WX-LOW", new BigDecimal("0.01"), "CNY", true, "hashlow")).error().code());
    assertEquals("PAYMENT_CURRENCY_MISMATCH", assertThrows(BusinessException.class, () -> service.processCallback(
        10L, "PAY-001", "WECHAT", "WX-USD", new BigDecimal("9500.00"), "USD", true, "hashusd")).error().code());
    assertEquals("PENDING", service.findByPaymentNo(10L, "PAY-001").orElseThrow().status());

    assertEquals("SUCCEEDED", service.processCallback(
        10L, "PAY-001", "WECHAT", "WX-999", new BigDecimal("9500.00"), "CNY", true, "hash1"));
    assertEquals("IDEMPOTENT_REPLAY", service.processCallback(
        10L, "PAY-001", "WECHAT", "WX-999", new BigDecimal("9500.00"), "CNY", true, "hash1"));
  }
}
