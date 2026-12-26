package cc.ivera.alop.payment.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class PaymentTenantTerminationReadinessControllerTest {

  private static DataSource newDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:pay_ready_" + System.nanoTime() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE payment_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE refund_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL)");
    }
    return ds;
  }

  @Test
  void failsClosedOnMissingConfigOrBadTokenAndReportsBlockers() throws Exception {
    DataSource ds = newDb();
    PaymentTenantTerminationReadinessController unconfigured = new PaymentTenantTerminationReadinessController(ds, "");
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unconfigured.check("tok", 10L).getStatusCode());

    PaymentTenantTerminationReadinessController controller = new PaymentTenantTerminationReadinessController(ds, "tok-1");
    assertEquals(HttpStatus.FORBIDDEN, controller.check("wrong", 10L).getStatusCode());
    assertEquals(HttpStatus.BAD_REQUEST, controller.check("tok-1", 0L).getStatusCode());

    ResponseEntity<PaymentTenantTerminationReadinessController.ReadinessResponse> clean = controller.check("tok-1", 10L);
    assertEquals(HttpStatus.OK, clean.getStatusCode());
    assertTrue(clean.getBody().ready());

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO payment_order VALUES (1, 10, 'SUCCEEDED')");
      st.execute("INSERT INTO payment_order VALUES (2, 10, 'UNKNOWN')");
      st.execute("INSERT INTO refund_order VALUES (3, 10, 'PROCESSING')");
    }

    ResponseEntity<PaymentTenantTerminationReadinessController.ReadinessResponse> blocked = controller.check("tok-1", 10L);
    assertEquals(HttpStatus.OK, blocked.getStatusCode());
    assertFalse(blocked.getBody().ready());
    List<String> blockers = blocked.getBody().blockers();
    assertTrue(blockers.contains("inflight_payments"));
    assertTrue(blockers.contains("inflight_refunds"));
  }
}
