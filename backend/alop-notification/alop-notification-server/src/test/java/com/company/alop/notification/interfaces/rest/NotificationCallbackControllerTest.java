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
      st.execute("INSERT INTO notification_delivery VALUES (10, 10, 1, 'SMS', 'T1', 1, 'ALI_SMS', 'pm-cb-1', 'req-1', 'SENT', 0, NULL, NULL, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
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
  }
}
