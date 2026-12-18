package com.company.alop.notification.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class NotificationDispatchServiceTest {

  @Test
  void deduplicatesNotificationMessagesByTenantAndDedupKey() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:noti_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE notification_message (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, message_no VARCHAR(64) NOT NULL, category VARCHAR(32) NOT NULL, business_type VARCHAR(64) NOT NULL, business_id BIGINT NOT NULL, rule_code VARCHAR(64) NOT NULL, trigger_key VARCHAR(128) NOT NULL, recipient_ref_type VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, priority INT NOT NULL DEFAULT 100, dedup_key VARCHAR(256) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, UNIQUE(tenant_id, dedup_key))");
    }
    NotificationDispatchService svc = new NotificationDispatchService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    long id1 = svc.enqueueIdempotent(10L, "MSG-1", "BILLING", "BILL", 500L, "BILL_DUE", "DUE_3D", "CUSTOMER", "bill:500:due3d");
    long id2 = svc.enqueueIdempotent(10L, "MSG-2", "BILLING", "BILL", 500L, "BILL_DUE", "DUE_3D", "CUSTOMER", "bill:500:due3d");
    assertEquals(id1, id2);
  }
}
