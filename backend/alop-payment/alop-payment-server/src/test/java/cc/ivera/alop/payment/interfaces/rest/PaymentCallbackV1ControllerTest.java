package cc.ivera.alop.payment.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class PaymentCallbackV1ControllerTest {

  @Test
  void failsClosedWithoutSecretRejectsForgedBodyBooleanAndAcceptsValidHmac() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:paycb_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE payment_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, idempotency_key VARCHAR(128), version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_business_relation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, expected_amount DECIMAL(18,2) NOT NULL)");
      st.execute("CREATE TABLE payment_attempt (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, attempt_no VARCHAR(64) NOT NULL, payment_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_method VARCHAR(64) NOT NULL, merchant_config_id BIGINT NOT NULL, provider_request_no VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_order_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, provider_merchant_id VARCHAR(64) NOT NULL DEFAULT '', channel_trade_no VARCHAR(128) NOT NULL, transaction_type VARCHAR(32) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, status VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL, raw_payload_hash VARCHAR(128), UNIQUE (channel, provider_merchant_id, channel_trade_no))");
      st.execute("CREATE TABLE payment_callback_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, payment_no VARCHAR(64), body_hash VARCHAR(128) NOT NULL, signature_valid TINYINT NOT NULL, process_result VARCHAR(64) NOT NULL, received_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE tenant_payment_merchant (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, merchant_mode VARCHAR(32) NOT NULL, merchant_id VARCHAR(128) NOT NULL, app_id VARCHAR(128), credential_ref VARCHAR(512) NOT NULL, certificate_ref VARCHAR(512), status VARCHAR(32) NOT NULL, priority INT NOT NULL DEFAULT 100, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, created_by BIGINT, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0)");
    }

    PaymentLifecycleService svc = new PaymentLifecycleService(
        ds, new AtomicLong(1000L)::incrementAndGet, Clock.systemUTC());
    svc.createMerchant(10L, "WECHAT", "TENANT_MERCHANT", "1600001234", "wx123", "secret://wx/key", null,
        Instant.parse("2026-01-01T00:00:00Z"), null, 1L);
    var intent = svc.createPaymentIntent(
        10L, 300L, "WECHAT_MINI_PROGRAM", new BigDecimal("500.00"), "idem-cb-1",
        List.of(new PaymentLifecycleService.BusinessTargetCmd("BILL", 1L, new BigDecimal("500.00"))));

    String rawBody = "{\"paymentNo\":\"" + intent.paymentNo()
        + "\",\"channelTradeNo\":\"WX-TRADE-1\",\"amount\":500.00,\"currency\":\"CNY\",\"signatureValid\":true}";

    // 1. Unconfigured secret -> 503 fail-closed
    PaymentCallbackV1Controller unconfigured = new PaymentCallbackV1Controller(svc);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unconfigured.paymentCallback("wechat", null, rawBody).getStatusCode());

    // 2. Configured secret, missing/bad signature -> 403 even with signatureValid:true in body
    String secret = "top-secret-hmac-key";
    PaymentCallbackV1Controller controller = new PaymentCallbackV1Controller(svc, secret);
    assertEquals(HttpStatus.FORBIDDEN, controller.paymentCallback("wechat", null, rawBody).getStatusCode());
    assertEquals(HttpStatus.FORBIDDEN, controller.paymentCallback("wechat", "deadbeef", rawBody).getStatusCode());

    // 3. Valid HMAC-SHA256 signature -> 200 OK
    String validSig = PaymentCallbackV1Controller.hmacSha256Hex(secret, rawBody);
    ResponseEntity<PaymentCallbackV1Controller.CallbackResponse> ok = controller.paymentCallback("wechat", validSig, rawBody);
    assertEquals(HttpStatus.OK, ok.getStatusCode());

    // 4. Timestamp + Nonce replay protection (required mode)
    Instant fixedNow = Instant.parse("2026-12-19T12:00:00Z");
    PaymentCallbackV1Controller strict = new PaymentCallbackV1Controller(
        svc, secret, true, 300L, Clock.fixed(fixedNow, java.time.ZoneOffset.UTC));
    assertEquals(HttpStatus.FORBIDDEN, strict.paymentCallback("wechat", validSig, null, null, rawBody).getStatusCode());
    String oldTs = Long.toString(fixedNow.getEpochSecond() - 600L);
    String oldSig = PaymentCallbackV1Controller.hmacSha256Hex(secret, oldTs + ".n1." + rawBody);
    assertEquals(HttpStatus.FORBIDDEN, strict.paymentCallback("wechat", oldSig, oldTs, "n1", rawBody).getStatusCode());
    String freshTs = Long.toString(fixedNow.getEpochSecond());
    String freshSig = PaymentCallbackV1Controller.hmacSha256Hex(secret, freshTs + ".nonce-1." + rawBody);
    assertEquals(HttpStatus.OK, strict.paymentCallback("wechat", freshSig, freshTs, "nonce-1", rawBody).getStatusCode());
    ResponseEntity<PaymentCallbackV1Controller.CallbackResponse> replay = strict.paymentCallback("wechat", freshSig, freshTs, "nonce-1", rawBody);
    assertEquals(HttpStatus.FORBIDDEN, replay.getStatusCode());
    assertEquals("REPLAY_DETECTED", replay.getBody().code());
    // Nonce without timestamp must be rejected
    assertEquals(HttpStatus.FORBIDDEN, strict.paymentCallback("wechat", freshSig, null, "nonce-2", rawBody).getStatusCode());

    // 5. Replay store outage fails closed with 503 so provider retries instead of dropping
    PaymentCallbackV1Controller outage = new PaymentCallbackV1Controller(
        svc, secret, true, 300L, Clock.fixed(fixedNow, java.time.ZoneOffset.UTC),
        (k, ttl) -> { throw new cc.ivera.alop.framework.security.CallbackReplayGuard.CallbackReplayStoreException("redis down"); });
    ResponseEntity<PaymentCallbackV1Controller.CallbackResponse> storeErr = outage.paymentCallback("wechat", freshSig, freshTs, "nonce-1", rawBody);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, storeErr.getStatusCode());
    assertEquals("REPLAY_STORE_UNAVAILABLE", storeErr.getBody().code());

    // 6. keyId dual-secret rotation accepts k1/k2 and rejects unknown k99
    io.micrometer.core.instrument.simple.SimpleMeterRegistry registry =
        new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
    PaymentCallbackV1Controller rotating = new PaymentCallbackV1Controller(
        svc,
        cc.ivera.alop.framework.security.CallbackSecretResolver.fromCsv("sec-v2", "sec-v1", "k2=sec-v2,k1=sec-v1"),
        true, 300L, Clock.fixed(fixedNow, java.time.ZoneOffset.UTC),
        new cc.ivera.alop.framework.security.InMemoryCallbackReplayGuard(),
        registry);
    String k1Sig = PaymentCallbackV1Controller.hmacSha256Hex("sec-v1", freshTs + ".rot-1." + rawBody);
    assertEquals(HttpStatus.OK, rotating.paymentCallback("wechat", k1Sig, freshTs, "rot-1", "k1", rawBody).getStatusCode());
    String k99Sig = PaymentCallbackV1Controller.hmacSha256Hex("sec-v2", freshTs + ".rot-2." + rawBody);
    assertEquals(HttpStatus.FORBIDDEN, rotating.paymentCallback("wechat", k99Sig, freshTs, "rot-2", "k99", rawBody).getStatusCode());
    assertEquals(1.0, registry.counter("alop.payment.callback.requests", "kind", "payment", "outcome", "accepted").count());
    assertEquals(1.0, registry.counter("alop.payment.callback.requests", "kind", "payment", "outcome", "invalid_signature").count());

    // 7. Asymmetric RSA2 (SHA256withRSA) webhook verification with keyId isolation and replay guard
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
        rotating.paymentCallback("wechat", "ZmFrZQ==", "RSA2", freshTs, "rsa-unconf", "k1", rawBody).getStatusCode());
    assertEquals(HttpStatus.FORBIDDEN,
        rotating.paymentCallback("wechat", "ZmFrZQ==", "MD5", freshTs, "bad-alg", "k1", rawBody).getStatusCode());

    java.security.KeyPairGenerator kpg = java.security.KeyPairGenerator.getInstance("RSA");
    kpg.initialize(2048);
    java.security.KeyPair kp = kpg.generateKeyPair();
    String pubB64 = java.util.Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
    PaymentCallbackV1Controller rsaCtrl = new PaymentCallbackV1Controller(
        svc,
        new cc.ivera.alop.framework.security.CallbackSecretResolver(""),
        cc.ivera.alop.framework.security.CallbackPublicKeyResolver.fromCsv(pubB64, "", "rsa-k1=" + pubB64),
        true, 300L, Clock.fixed(fixedNow, java.time.ZoneOffset.UTC),
        new cc.ivera.alop.framework.security.InMemoryCallbackReplayGuard(),
        null);
    java.security.Signature signer = java.security.Signature.getInstance("SHA256withRSA");
    signer.initSign(kp.getPrivate());
    signer.update((freshTs + ".rsa-n1." + rawBody).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    String rsaSig = java.util.Base64.getEncoder().encodeToString(signer.sign());
    assertEquals(HttpStatus.OK,
        rsaCtrl.paymentCallback("alipay", rsaSig, "RSA2", freshTs, "rsa-n1", "rsa-k1", rawBody).getStatusCode());
    assertEquals(HttpStatus.FORBIDDEN,
        rsaCtrl.paymentCallback("alipay", rsaSig, "RSA2", freshTs, "rsa-n1", "rsa-k1", rawBody).getStatusCode());
    assertEquals(HttpStatus.FORBIDDEN,
        rsaCtrl.paymentCallback("alipay", rsaSig, "RSA2", freshTs, "rsa-n1", "rsa-unknown", rawBody).getStatusCode());
  }
}
