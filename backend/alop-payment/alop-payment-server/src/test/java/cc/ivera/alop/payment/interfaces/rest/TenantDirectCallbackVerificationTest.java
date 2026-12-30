package cc.ivera.alop.payment.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.framework.security.CallbackPublicKeyResolver;
import cc.ivera.alop.framework.security.CallbackSecretResolver;
import cc.ivera.alop.framework.security.InMemoryCallbackReplayGuard;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
import cc.ivera.alop.payment.application.service.TenantMerchantCallbackKeyResolver;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class TenantDirectCallbackVerificationTest {

  private static JdbcDataSource setupDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:pay_direct_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("""
          CREATE TABLE tenant_payment_merchant (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL,
            merchant_mode VARCHAR(32) NOT NULL, merchant_id VARCHAR(64) NOT NULL, app_id VARCHAR(64) NULL,
            credential_ref VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL,
            effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL,
            created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
          )
          """);
      st.execute("""
          CREATE TABLE payment_order (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_no VARCHAR(64) NOT NULL,
            customer_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_method VARCHAR(32) NOT NULL,
            amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, status VARCHAR(32) NOT NULL,
            idempotency_key VARCHAR(128) NOT NULL, intent_hash VARCHAR(128) NOT NULL,
            version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
          )
          """);
      st.execute("""
          CREATE TABLE payment_business_relation (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL,
            business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL
          )
          """);
      st.execute("""
          CREATE TABLE payment_attempt (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL,
            attempt_no INT NOT NULL, channel VARCHAR(32) NOT NULL, payment_method VARCHAR(32) NOT NULL DEFAULT 'MINIAPP',
            merchant_config_id BIGINT NULL, channel_request_no VARCHAR(64) NOT NULL, status VARCHAR(32) NOT NULL,
            expire_at TIMESTAMP NULL, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
          )
          """);
      st.execute("""
          CREATE TABLE payment_transaction (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL,
            channel VARCHAR(32) NOT NULL, provider_merchant_id VARCHAR(64) NOT NULL DEFAULT '',
            channel_trade_no VARCHAR(128) NOT NULL,
            transaction_type VARCHAR(32) NOT NULL, amount DECIMAL(18,2) NOT NULL,
            currency CHAR(3) NOT NULL, status VARCHAR(32) NOT NULL,
            occurred_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, raw_payload_hash VARCHAR(128) NULL,
            UNIQUE (channel, provider_merchant_id, channel_trade_no)
          )
          """);
      st.execute("""
          CREATE TABLE payment_callback_log (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL DEFAULT 0, channel VARCHAR(32) NOT NULL,
            request_id VARCHAR(128) NULL, merchant_ref VARCHAR(128) NULL, payment_no VARCHAR(64) NULL,
            body_hash VARCHAR(128) NOT NULL, signature_valid TINYINT NOT NULL, process_result VARCHAR(64) NOT NULL,
            received_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
          )
          """);
      st.execute("""
          CREATE TABLE integration_task (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, task_type VARCHAR(64) NOT NULL,
            business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, error_code VARCHAR(64) NULL,
            error_message VARCHAR(512) NULL, payload_json TEXT NULL, status VARCHAR(32) NOT NULL,
            retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL,
            created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
          )
          """);

      // Tenant 100 (direct merchant A) and Tenant 200 (direct merchant B)
      st.execute("INSERT INTO tenant_payment_merchant (id, tenant_id, channel, merchant_mode, merchant_id, app_id, credential_ref, status, effective_from) VALUES "
          + "(11, 100, 'WECHAT', 'TENANT_DIRECT', 'mch-A', 'app-A', 'secret://tenant-100/wechat', 'ACTIVE', '2020-01-01 00:00:00'),"
          + "(22, 200, 'WECHAT', 'TENANT_DIRECT', 'mch-B', 'app-B', 'secret://tenant-200/wechat', 'ACTIVE', '2020-01-01 00:00:00'),"
          + "(33, 300, 'WECHAT', 'TENANT_DIRECT', 'mch-C', 'app-C', 'secret://tenant-300/missing', 'ACTIVE', '2020-01-01 00:00:00')");
      st.execute("INSERT INTO payment_order (id, tenant_id, payment_no, customer_id, channel, payment_method, amount, currency, status, idempotency_key, intent_hash, version) VALUES "
          + "(1001, 100, 'PAY-A-1', 501, 'WECHAT', 'MINIAPP', 5200.00, 'CNY', 'PAYING', 'idem-a', 'hash-a', 0),"
          + "(3001, 300, 'PAY-C-1', 503, 'WECHAT', 'MINIAPP', 4200.00, 'CNY', 'PAYING', 'idem-c', 'hash-c', 0)");
      st.execute("INSERT INTO payment_attempt (id, tenant_id, payment_order_id, attempt_no, channel, merchant_config_id, channel_request_no, status) VALUES "
          + "(101, 100, 1001, 1, 'WECHAT', 11, 'req-a-1', 'SENT'),"
          + "(301, 300, 3001, 1, 'WECHAT', 33, 'req-c-1', 'SENT')");
    }
    return ds;
  }

  @Test
  void strictlyIsolatesTenantDirectMerchantKeysAndNeverFallsBackToPlatformKey() throws Exception {
    JdbcDataSource ds = setupDb();
    PaymentLifecycleService svc = new PaymentLifecycleService(ds, new AtomicLong(9000L)::incrementAndGet, Clock.systemUTC());
    CallbackSecretResolver platformSecret = new CallbackSecretResolver("platform-global-secret");
    TenantMerchantCallbackKeyResolver directResolver = TenantMerchantCallbackKeyResolver.fromMap(Map.of(
        "secret://tenant-100/wechat", "tenant-a-direct-secret",
        "secret://tenant-200/wechat", "tenant-b-direct-secret"));

    PaymentCallbackV1Controller controller = new PaymentCallbackV1Controller(
        svc, platformSecret, new CallbackPublicKeyResolver("", "", Map.of()), directResolver,
        false, 300L, Clock.systemUTC(), new InMemoryCallbackReplayGuard(), null);

    String payloadA = "{\"paymentNo\":\"PAY-A-1\",\"channelTradeNo\":\"wx-tx-a1\",\"amount\":5200.00,\"currency\":\"CNY\",\"merchantId\":\"mch-A\",\"appId\":\"app-A\"}";

    // 1. Cross-tenant forgery: Tenant A order signed with Tenant B's secret -> 403
    String sigB = PaymentCallbackV1Controller.hmacSha256Hex("tenant-b-direct-secret", payloadA);
    ResponseEntity<PaymentCallbackV1Controller.CallbackResponse> forged = controller.paymentCallback("WECHAT", sigB, null, null, null, null, payloadA);
    assertEquals(HttpStatus.FORBIDDEN, forged.getStatusCode());
    assertEquals("INVALID_SIGNATURE", forged.getBody().code());

    // 2. Platform global key fallback blocked: Tenant A direct order signed with platform secret -> 403
    String sigPlatform = PaymentCallbackV1Controller.hmacSha256Hex("platform-global-secret", payloadA);
    ResponseEntity<PaymentCallbackV1Controller.CallbackResponse> fallback = controller.paymentCallback("WECHAT", sigPlatform, null, null, null, null, payloadA);
    assertEquals(HttpStatus.FORBIDDEN, fallback.getStatusCode());
    assertEquals("INVALID_SIGNATURE", fallback.getBody().code());

    // 3. Unconfigured tenant direct credentialRef fails closed -> 503
    String payloadC = "{\"paymentNo\":\"PAY-C-1\",\"channelTradeNo\":\"wx-tx-c1\",\"amount\":4200.00,\"currency\":\"CNY\",\"merchantId\":\"mch-C\",\"appId\":\"app-C\"}";
    ResponseEntity<PaymentCallbackV1Controller.CallbackResponse> unconf = controller.paymentCallback("WECHAT", sigPlatform, null, null, null, null, payloadC);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unconf.getStatusCode());
    assertEquals("CALLBACK_VERIFIER_NOT_CONFIGURED", unconf.getBody().code());

    // 4. Legitimate callback signed with Tenant A's own direct secret -> 200 OK
    String sigA = PaymentCallbackV1Controller.hmacSha256Hex("tenant-a-direct-secret", payloadA);
    ResponseEntity<PaymentCallbackV1Controller.CallbackResponse> ok = controller.paymentCallback("WECHAT", sigA, null, null, null, null, payloadA);
    assertEquals(HttpStatus.OK, ok.getStatusCode());
    assertEquals("SUCCEEDED", ok.getBody().result());
  }
}
