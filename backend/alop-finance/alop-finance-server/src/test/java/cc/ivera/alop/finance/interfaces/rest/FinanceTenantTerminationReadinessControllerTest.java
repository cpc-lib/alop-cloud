package cc.ivera.alop.finance.interfaces.rest;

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

class FinanceTenantTerminationReadinessControllerTest {

  private static DataSource newDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:fin_ready_" + System.nanoTime() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE receivable (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, outstanding_amount DECIMAL(18,2) NOT NULL)");
      st.execute("CREATE TABLE unidentified_collection (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE security_deposit_account (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, available_balance DECIMAL(18,2) NOT NULL)");
      st.execute("CREATE TABLE refund_amount_reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE reconciliation_exception (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL)");
    }
    return ds;
  }

  @Test
  void detectsFinanceBlockersAcrossAllTablesAndIgnoresOtherTenants() throws Exception {
    DataSource ds = newDb();
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO receivable VALUES (1, 10, 'OVERDUE', 500.00)");
      st.execute("INSERT INTO security_deposit_account VALUES (2, 10, 'ACTIVE', 1000.00)");
      st.execute("INSERT INTO reconciliation_exception VALUES (3, 20, 'OPEN')");
    }
    FinanceTenantTerminationReadinessController controller =
        new FinanceTenantTerminationReadinessController(ds, "secret");

    ResponseEntity<FinanceTenantTerminationReadinessController.ReadinessResponse> blocked = controller.check("secret", 10L);
    assertEquals(HttpStatus.OK, blocked.getStatusCode());
    assertFalse(blocked.getBody().ready());
    List<String> blockers = blocked.getBody().blockers();
    assertTrue(blockers.contains("open_receivables"));
    assertTrue(blockers.contains("held_security_deposits"));
    assertFalse(blockers.contains("open_reconciliation_exceptions"));

    ResponseEntity<FinanceTenantTerminationReadinessController.ReadinessResponse> clean = controller.check("secret", 30L);
    assertEquals(HttpStatus.OK, clean.getStatusCode());
    assertTrue(clean.getBody().ready());
  }
}
