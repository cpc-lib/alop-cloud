package com.company.alop.payment.application.service;

import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class PaymentLifecycleInvariantTest {

  @Test
  void doesNotCreateAnotherAttemptWhileTheCurrentAttemptIsActive() throws Exception {
    PaymentLifecycleService service = newService();
    var order = service.createPaymentIntent(
        10L, 300L, "WECHAT_MINI_PROGRAM", new BigDecimal("100.00"), "idem-active",
        List.of(new PaymentLifecycleService.BusinessTargetCmd(
            "RECEIVABLE", 1L, new BigDecimal("100.00"))));

    assertThrows(BusinessException.class,
        () -> service.createPaymentAttempt(10L, order.paymentNo(), "ALIPAY_APP"));
  }

  @Test
  void doesNotCreateAnotherAttemptWhenTheCurrentAttemptIsUnknown() throws Exception {
    PaymentLifecycleService service = newService();
    var order = service.createPaymentIntent(
        10L, 300L, "WECHAT_MINI_PROGRAM", new BigDecimal("100.00"), "idem-unknown",
        List.of(new PaymentLifecycleService.BusinessTargetCmd(
            "RECEIVABLE", 2L, new BigDecimal("100.00"))));
    try (Connection connection = serviceDataSource.getConnection(); Statement statement = connection.createStatement()) {
      statement.executeUpdate("UPDATE payment_attempt SET status = 'UNKNOWN' WHERE payment_order_id = "
          + findOrderId(connection, order.paymentNo()));
    }

    assertThrows(BusinessException.class,
        () -> service.createPaymentAttempt(10L, order.paymentNo(), "ALIPAY_APP"));
  }

  private static JdbcDataSource serviceDataSource;

  private static PaymentLifecycleService newService() throws Exception {
    JdbcDataSource dataSource = new JdbcDataSource();
    dataSource.setURL("jdbc:h2:mem:pay_invariant_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    serviceDataSource = dataSource;
    try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
      statement.execute("CREATE TABLE payment_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, idempotency_key VARCHAR(128), version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      statement.execute("CREATE TABLE payment_business_relation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, expected_amount DECIMAL(18,2) NOT NULL)");
      statement.execute("CREATE TABLE payment_attempt (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, attempt_no VARCHAR(64) NOT NULL, payment_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_method VARCHAR(64) NOT NULL, merchant_config_id BIGINT NOT NULL, provider_request_no VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      statement.execute("CREATE TABLE tenant_payment_merchant (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, merchant_mode VARCHAR(32) NOT NULL, merchant_id VARCHAR(128) NOT NULL, app_id VARCHAR(128), credential_ref VARCHAR(512) NOT NULL, certificate_ref VARCHAR(512), status VARCHAR(32) NOT NULL, priority INT NOT NULL DEFAULT 100, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, created_by BIGINT, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0)");
    }
    return new PaymentLifecycleService(dataSource, new AtomicLong(1000L)::incrementAndGet, Clock.systemUTC());
  }

  private static long findOrderId(Connection connection, String paymentNo) throws Exception {
    try (var statement = connection.prepareStatement("SELECT id FROM payment_order WHERE payment_no = ?")) {
      statement.setString(1, paymentNo);
      try (var result = statement.executeQuery()) {
        result.next();
        return result.getLong(1);
      }
    }
  }
}
