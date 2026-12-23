package com.company.alop.notification.application.service;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.h2.jdbcx.JdbcDataSource;

class NotificationConfigurationContractTest {

  @Test
  void ruleRejectsUnknownChannelAndProviderRejectsInlineCredential() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:notif_config_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE notification_rule (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, rule_code VARCHAR(64) NOT NULL, business_event_type VARCHAR(128) NOT NULL, category VARCHAR(32) NOT NULL, recipient_strategy VARCHAR(64) NOT NULL, channel_json VARCHAR(512) NOT NULL, template_mapping_json VARCHAR(512) NOT NULL, fallback_policy VARCHAR(32) NOT NULL, quiet_hour_policy VARCHAR(32) NOT NULL, priority INT NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE notification_provider_config (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, provider_mode VARCHAR(32) NOT NULL, provider_code VARCHAR(64) NOT NULL, sender_identity VARCHAR(256) NULL, credential_ref VARCHAR(512) NOT NULL, callback_secret_ref VARCHAR(512) NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }
    NotificationManagementService service = new NotificationManagementService(ds,
        new AtomicLong(1L)::incrementAndGet, Clock.systemUTC());

    assertThrows(IllegalArgumentException.class, () -> service.createRule(
        10L, "BILL_DUE", "billing.bill.issued.v1", "TRANSACTIONAL", "CUSTOMER_PRIMARY",
        List.of("PUSH"), "NONE", 100, "DEFAULT"));
    assertThrows(IllegalArgumentException.class, () -> service.createProviderConfig(
        10L, "EMAIL", "PLATFORM_PROVIDER", "SMTP", "noreply@example.test",
        "plain-secret", null));
  }
}
