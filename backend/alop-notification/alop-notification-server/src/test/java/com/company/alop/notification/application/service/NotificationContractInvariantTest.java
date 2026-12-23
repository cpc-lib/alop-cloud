package com.company.alop.notification.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import com.company.alop.framework.common.error.BusinessException;

class NotificationContractInvariantTest {

  @Test
  void idempotentEnqueueUsesCreatedStateAndKeepsTenantsSeparated() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:notif_contract_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE notification_message ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, message_no VARCHAR(64) NOT NULL, "
          + "category VARCHAR(32) NOT NULL, business_type VARCHAR(64) NOT NULL, business_id BIGINT NOT NULL, "
          + "rule_code VARCHAR(64) NOT NULL, trigger_key VARCHAR(128) NOT NULL, recipient_ref_type VARCHAR(32) NOT NULL, "
          + "status VARCHAR(32) NOT NULL, priority INT NOT NULL DEFAULT 100, dedup_key VARCHAR(256) NOT NULL, "
          + "created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, UNIQUE(tenant_id, dedup_key))");
    }

    NotificationDispatchService service = new NotificationDispatchService(ds,
        new AtomicLong(1L)::incrementAndGet, Clock.systemUTC());
    long tenant10 = service.enqueueIdempotent(
        10L, "MSG-1", "TRANSACTIONAL", "BILL", 500L, "BILL_DUE", "DUE_3D", "CUSTOMER", "bill:500:due3d");
    long duplicate = service.enqueueIdempotent(
        10L, "MSG-2", "TRANSACTIONAL", "BILL", 500L, "BILL_DUE", "DUE_3D", "CUSTOMER", "bill:500:due3d");
    long tenant20 = service.enqueueIdempotent(
        20L, "MSG-3", "TRANSACTIONAL", "BILL", 500L, "BILL_DUE", "DUE_3D", "CUSTOMER", "bill:500:due3d");

    assertEquals(tenant10, duplicate);
    assertEquals(3L, tenant20);
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         var rs = st.executeQuery("SELECT status FROM notification_message WHERE tenant_id = 10")) {
      rs.next();
      assertEquals("CREATED", rs.getString(1));
    }
  }

  @Test
  void templatePreviewRejectsMissingVariablesBeforeProviderUse() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:notif_template_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE notification_template ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, template_code VARCHAR(64) NOT NULL, "
          + "channel VARCHAR(32) NOT NULL, category VARCHAR(32) NOT NULL, version_no INT NOT NULL, "
          + "subject_template VARCHAR(512), body_template VARCHAR(2048) NOT NULL, plain_text_template VARCHAR(2048), "
          + "provider_template_ref VARCHAR(256), status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL)");
    }

    NotificationManagementService service = new NotificationManagementService(ds,
        new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    service.createTemplate(10L, "BILL", "EMAIL", "TRANSACTIONAL",
        "Bill ${billNo}", "Amount ${amount}", null, null);

    BusinessException missing = assertThrows(BusinessException.class,
        () -> service.previewTemplate(10L, "BILL", "EMAIL", Map.of("billNo", "B-1")));

    assertEquals("NOTIFICATION_TEMPLATE_VARIABLE_MISSING", missing.error().code());
  }
}
