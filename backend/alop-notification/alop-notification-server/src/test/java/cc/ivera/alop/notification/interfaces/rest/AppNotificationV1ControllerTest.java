package cc.ivera.alop.notification.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AppNotificationV1ControllerTest {

  @Test
  void listsNotificationsAndMarksReadScopedByTenant() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_noti_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE notification_message ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, message_no VARCHAR(64) NOT NULL, "
          + "category VARCHAR(32) NOT NULL, business_type VARCHAR(64) NOT NULL, business_id BIGINT NOT NULL, "
          + "rule_code VARCHAR(64) NOT NULL, recipient_ref_id BIGINT NULL, status VARCHAR(32) NOT NULL, "
          + "completed_at TIMESTAMP NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO notification_message VALUES "
          + "(901, 10, 'NM-901', 'TRANSACTIONAL', 'BILL', 100, 'BILL_DUE', 300, 'SENT', NULL, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }

    AppNotificationV1Controller controller = new AppNotificationV1Controller(ds);

    TenantContext t10 = new TenantContext(10L, 100L, 300L);
    TenantContext otherSameTenant = new TenantContext(10L, 101L, 999L);
    TenantContext t20 = new TenantContext(20L, 200L, 301L);
    ResponseEntity<ApiEnvelope<List<AppNotificationV1Controller.CustomerNotificationItem>>> unreadBefore = controller.listMyNotifications(t10, true, "t1");
    assertEquals(HttpStatus.OK, unreadBefore.getStatusCode());
    List<AppNotificationV1Controller.CustomerNotificationItem> listBefore = unreadBefore.getBody().data();
    assertEquals(1, listBefore.size());

    // Same-tenant different user MUST NOT view or mark read another user's notification
    List<AppNotificationV1Controller.CustomerNotificationItem> otherList = controller.listMyNotifications(otherSameTenant, true, "t1b").getBody().data();
    assertEquals(0, otherList.size());
    assertEquals(HttpStatus.NOT_FOUND, controller.markRead(otherSameTenant, 901L, "t1c").getStatusCode());

    ResponseEntity<ApiEnvelope<AppNotificationV1Controller.MarkReadResponse>> readResp = controller.markRead(t10, 901L, "t2");
    assertEquals(HttpStatus.OK, readResp.getStatusCode());

    ResponseEntity<ApiEnvelope<List<AppNotificationV1Controller.CustomerNotificationItem>>> unreadAfter = controller.listMyNotifications(t10, true, "t3");
    List<AppNotificationV1Controller.CustomerNotificationItem> listAfter = unreadAfter.getBody().data();
    assertEquals(0, listAfter.size());

    assertEquals(HttpStatus.NOT_FOUND, controller.markRead(t20, 901L, "t4").getStatusCode());
  }
}
