package com.company.alop.notification.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class NotificationManagementServiceTest {

  @Test
  void managesRulesTemplatesMaskedProvidersDeliveriesPreferencesAndCallbacks() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:notimgmt_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE notification_rule (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, rule_code VARCHAR(64) NOT NULL, business_event_type VARCHAR(128) NOT NULL, category VARCHAR(32) NOT NULL, recipient_strategy VARCHAR(64) NOT NULL, channel_json VARCHAR(512) NOT NULL, template_mapping_json VARCHAR(512) NOT NULL, fallback_policy VARCHAR(32) NOT NULL, quiet_hour_policy VARCHAR(32) NOT NULL, priority INT NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE notification_template (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, template_code VARCHAR(64) NOT NULL, channel VARCHAR(32) NOT NULL, category VARCHAR(32) NOT NULL, version_no INT NOT NULL, subject_template VARCHAR(512) NULL, body_template VARCHAR(2048) NOT NULL, plain_text_template VARCHAR(2048) NULL, provider_template_ref VARCHAR(256) NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE notification_provider_config (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, provider_mode VARCHAR(32) NOT NULL, provider_code VARCHAR(64) NOT NULL, sender_identity VARCHAR(256) NULL, credential_ref VARCHAR(512) NOT NULL, callback_secret_ref VARCHAR(512) NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE notification_message (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, message_no VARCHAR(64) NOT NULL, category VARCHAR(32) NOT NULL, business_type VARCHAR(64) NOT NULL, business_id BIGINT NOT NULL, rule_code VARCHAR(64) NOT NULL, trigger_key VARCHAR(128) NOT NULL, recipient_ref_type VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, priority INT NOT NULL DEFAULT 100, dedup_key VARCHAR(256) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE notification_delivery (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, notification_message_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, template_code VARCHAR(64) NOT NULL, template_version INT NOT NULL, provider_code VARCHAR(64) NULL, provider_message_id VARCHAR(256) NULL, provider_request_no VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, delivered_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE notification_delivery_attempt (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, delivery_id BIGINT NOT NULL, attempt_no INT NOT NULL, provider_request_no VARCHAR(128) NOT NULL, result_type VARCHAR(32) NOT NULL, attempted_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE notification_recipient_preference (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, subject_type VARCHAR(32) NOT NULL, subject_id BIGINT NOT NULL, marketing_email_enabled TINYINT NOT NULL DEFAULT 1, marketing_sms_enabled TINYINT NOT NULL DEFAULT 1, transactional_email_enabled TINYINT NOT NULL DEFAULT 1, transactional_sms_enabled TINYINT NOT NULL DEFAULT 1, preferred_channel VARCHAR(32) NULL, version INT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO notification_message VALUES (1, 10, 'NM-1', 'TRANSACTIONAL', 'BILL', 500, 'BILL_DUE', 'DUE_3D', 'CUSTOMER', 'PENDING', 100, 'k1', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO notification_delivery VALUES (10, 10, 1, 'EMAIL', 'BILL_REMIND', 1, 'ALI_EMAIL', 'pm-001', 'req-001', 'FAILED', 0, NULL, NULL, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }

    NotificationManagementService svc = new NotificationManagementService(
        ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    svc.createRule(10L, "BILL_DUE", "BILL_ISSUED", "TRANSACTIONAL", "CUSTOMER_PRIMARY", List.of("EMAIL"), "NONE", 10, "DEFAULT");
    assertEquals(1, svc.listRules(10L).size());

    svc.createTemplate(10L, "BILL_REMIND", "EMAIL", "TRANSACTIONAL", "Bill ${billNo}", "Amount due: ${amount}", null, null);
    Map<String, Object> rendered = svc.previewTemplate(10L, "BILL_REMIND", "EMAIL", Map.of("billNo", "B-01", "amount", "500.00"));
    assertEquals("Bill B-01", rendered.get("renderedSubject"));

    NotificationManagementService.ProviderConfigView p = svc.createProviderConfig(
        10L, "EMAIL", "PLATFORM_PROVIDER", "ALI_EMAIL", "noreply@alop.test", "secret://ali/email/token", null);
    assertTrue(p.credentialRefMasked().contains("****"));
    assertEquals(1, svc.listProviderConfigs(10L).size());

    assertEquals("RETRY_QUEUED", svc.retryDelivery(10L, 10L, "retry-key-001").status());
    assertEquals("RETRY_QUEUED", svc.retryDelivery(10L, 10L, "retry-key-001").status());
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("UPDATE notification_delivery SET status = 'SENT' WHERE id = 10");
    }
    assertEquals("DELIVERED", svc.processProviderCallback("EMAIL", "ALI_EMAIL", "pm-001", "DELIVERED").get("status"));
    assertEquals("DELIVERED", svc.listDeliveries(10L, "DELIVERED", "EMAIL", "BILL", 500L).get(0).status());

    assertEquals(0, svc.upsertPreference(10L, "CUSTOMER", 300L, false, false, true, true, "EMAIL").version());
    assertEquals("EMAIL", svc.getPreference(10L, "CUSTOMER", 300L).preferredChannel());
  }
}
