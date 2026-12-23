package com.company.alop.notification.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.notification.application.service.NotificationManagementService;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class NotificationCallbackControllerTest {

  @Test
  void failsClosedWithoutSecretRejectsInvalidSigAndAcceptsValidHmac() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:noticb_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE notification_delivery (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, notification_message_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, template_code VARCHAR(64) NOT NULL, template_version INT NOT NULL, provider_code VARCHAR(64) NULL, provider_message_id VARCHAR(256) NULL, provider_request_no VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, delivered_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE notification_provider_config (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, provider_mode VARCHAR(32) NOT NULL, provider_code VARCHAR(64) NOT NULL, sender_identity VARCHAR(256) NULL, credential_ref VARCHAR(512) NOT NULL, callback_secret_ref VARCHAR(512) NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO notification_delivery VALUES (10, 10, 1, 'SMS', 'T1', 1, 'ALI_SMS', 'pm-cb-1', 'req-1', 'SENT', 0, NULL, NULL, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO notification_provider_config VALUES (1, 10, 'SMS', 'PLATFORM_PROVIDER', 'ALI_SMS', NULL, 'secret://sms', 'secret://callback', 'ACTIVE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO notification_delivery VALUES (20, 20, 2, 'SMS', 'T1', 1, 'ALI_SMS', 'pm-foreign', 'req-2', 'SENT', 0, NULL, NULL, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }

    NotificationManagementService svc = new NotificationManagementService(
        ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    String body = "{\"providerMessageId\":\"pm-cb-1\",\"status\":\"DELIVERED\"}";

    NotificationCallbackController unconfigured = new NotificationCallbackController(svc);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unconfigured.smsCallback("ALI_SMS", null, body).getStatusCode());

    String secret = "notify-webhook-secret";
    NotificationCallbackController controller = new NotificationCallbackController(svc, secret);
    assertEquals(HttpStatus.FORBIDDEN, controller.smsCallback("ALI_SMS", null, body).getStatusCode());
    assertEquals(HttpStatus.FORBIDDEN, controller.smsCallback("ALI_SMS", "bad-sig", body).getStatusCode());

    String validSig = NotificationCallbackController.hmacSha256Hex(secret, body);
    assertEquals(HttpStatus.OK, controller.smsCallback("ALI_SMS", validSig, body).getStatusCode());

    String foreignBody = "{\"tenantId\":20,\"providerMessageId\":\"pm-foreign\",\"status\":\"DELIVERED\"}";
    String foreignSig = NotificationCallbackController.hmacSha256Hex(secret, foreignBody);
    var foreign = controller.smsCallback("ALI_SMS", foreignSig, foreignBody);
    assertEquals(HttpStatus.OK, foreign.getStatusCode());
    assertEquals(false, foreign.getBody().get("updated"));

    // Terminal-state protection: late FAILED receipt must NOT overwrite DELIVERED
    String failedBody = "{\"providerMessageId\":\"pm-cb-1\",\"status\":\"FAILED\"}";
    String failedSig = NotificationCallbackController.hmacSha256Hex(secret, failedBody);
    var lateFailed = controller.smsCallback("ALI_SMS", failedSig, failedBody);
    assertEquals(HttpStatus.OK, lateFailed.getStatusCode());
    assertEquals(false, lateFailed.getBody().get("updated"));
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery("SELECT status FROM notification_delivery WHERE id = 10")) {
      rs.next();
      assertEquals("DELIVERED", rs.getString(1));
    }
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery("SELECT status FROM notification_delivery WHERE id = 20")) {
      rs.next();
      assertEquals("SENT", rs.getString(1));
    }

    // Timestamp + Nonce replay protection
    java.time.Instant fixedNow = java.time.Instant.parse("2026-12-19T12:00:00Z");
    NotificationCallbackController strict = new NotificationCallbackController(
        svc, secret, true, 300L, Clock.fixed(fixedNow, java.time.ZoneOffset.UTC));
    assertEquals(HttpStatus.FORBIDDEN, strict.smsCallback("ALI_SMS", validSig, null, null, body).getStatusCode());
    String ts = Long.toString(fixedNow.getEpochSecond());
    String tsSig = NotificationCallbackController.hmacSha256Hex(secret, ts + ".n-1." + body);
    assertEquals(HttpStatus.OK, strict.smsCallback("ALI_SMS", tsSig, ts, "n-1", body).getStatusCode());
    var replay = strict.smsCallback("ALI_SMS", tsSig, ts, "n-1", body);
    assertEquals(HttpStatus.FORBIDDEN, replay.getStatusCode());
    assertEquals("REPLAY_DETECTED", replay.getBody().get("code"));

    // Replay store outage fails closed with 503 so provider retries
    NotificationCallbackController outage = new NotificationCallbackController(
        svc, secret, true, 300L, Clock.fixed(fixedNow, java.time.ZoneOffset.UTC),
        (k, ttl) -> { throw new com.company.alop.framework.security.CallbackReplayGuard.CallbackReplayStoreException("redis down"); });
    var storeErr = outage.smsCallback("ALI_SMS", tsSig, ts, "n-1", body);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, storeErr.getStatusCode());
    assertEquals("REPLAY_STORE_UNAVAILABLE", storeErr.getBody().get("code"));

    // keyId dual-secret rotation accepts k1 and rejects unknown k99
    NotificationCallbackController rotating = new NotificationCallbackController(
        svc,
        com.company.alop.framework.security.CallbackSecretResolver.fromCsv("n-v2", "n-v1", "k2=n-v2,k1=n-v1"),
        true, 300L, Clock.fixed(fixedNow, java.time.ZoneOffset.UTC),
        new com.company.alop.framework.security.InMemoryCallbackReplayGuard());
    String k1Sig = NotificationCallbackController.hmacSha256Hex("n-v1", ts + ".rn-1." + body);
    assertEquals(HttpStatus.OK, rotating.smsCallback("ALI_SMS", k1Sig, ts, "rn-1", "k1", body).getStatusCode());
    String k99Sig = NotificationCallbackController.hmacSha256Hex("n-v2", ts + ".rn-2." + body);
    assertEquals(HttpStatus.FORBIDDEN, rotating.smsCallback("ALI_SMS", k99Sig, ts, "rn-2", "k99", body).getStatusCode());
  }
}
