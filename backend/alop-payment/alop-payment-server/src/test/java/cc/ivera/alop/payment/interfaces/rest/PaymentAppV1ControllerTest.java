package cc.ivera.alop.payment.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class PaymentAppV1ControllerTest {

  @Test
  void blocksSameTenantCrossCustomerAccessOnPaymentDetailAndAttempt() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_pay_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE payment_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, idempotency_key VARCHAR(128), version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_business_relation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, expected_amount DECIMAL(18,2) NOT NULL)");
      st.execute("CREATE TABLE payment_attempt (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, attempt_no VARCHAR(64) NOT NULL, payment_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_method VARCHAR(64) NOT NULL, merchant_config_id BIGINT NOT NULL, provider_request_no VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE tenant_payment_merchant (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, merchant_mode VARCHAR(32) NOT NULL, merchant_id VARCHAR(128) NOT NULL, app_id VARCHAR(128), credential_ref VARCHAR(512) NOT NULL, certificate_ref VARCHAR(512), status VARCHAR(32) NOT NULL, priority INT NOT NULL DEFAULT 100, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, created_by BIGINT, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0)");
    }

    PaymentLifecycleService service = new PaymentLifecycleService(
        ds, new AtomicLong(1000L)::incrementAndGet, Clock.systemUTC());
    service.createMerchant(10L, "WECHAT", "TENANT_MERCHANT", "1600001234", "wx123", "secret://wx/key", null,
        Instant.parse("2026-01-01T00:00:00Z"), null, 1L);

    PaymentAppV1Controller controller = new PaymentAppV1Controller(service);
    TenantContext owner = new TenantContext(10L, 100L, 300L);
    TenantContext otherSameTenant = new TenantContext(10L, 101L, 999L);

    ResponseEntity<ApiEnvelope<Object>> created = controller.createPayment(
        owner, "idem-app-idor-1",
        new PaymentAppV1Controller.AppCreatePaymentReq(
            List.of(new PaymentLifecycleService.BusinessTargetCmd("RECEIVABLE", 801L, new BigDecimal("1000.00"))),
            "WECHAT_MINI_PROGRAM", new BigDecimal("1000.00"), "Rent", "/pages/payment/result"),
        "t1");
    assertEquals(HttpStatus.OK, created.getStatusCode());
    PaymentLifecycleService.PaymentOrderDetailView detail =
        (PaymentLifecycleService.PaymentOrderDetailView) created.getBody().data();

    assertEquals(HttpStatus.OK, controller.getPayment(owner, detail.paymentNo(), "t2").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.getPayment(otherSameTenant, detail.paymentNo(), "t3").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.createAttempt(
        otherSameTenant, detail.paymentNo(),
        new PaymentAppV1Controller.AppCreateAttemptReq("ALIPAY_APP", "/pages/payment/result"), "t4").getStatusCode());
    assertThrows(IllegalArgumentException.class, () -> service.getPaymentDetail(0L, detail.paymentNo()));
    assertThrows(IllegalArgumentException.class, () -> service.createPaymentAttempt(0L, detail.paymentNo(), "ALIPAY_APP"));
  }
}
