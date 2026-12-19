package com.company.alop.crm.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.framework.common.tenant.TenantContext;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AppCrmV1ControllerTest {

  @Test
  void createsViewingsListsMineAndFetchesTenantScopedQuotation() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_crm_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE viewing_appointment ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, viewing_no VARCHAR(64) NOT NULL, "
          + "customer_id BIGINT NOT NULL, opportunity_id BIGINT NULL, appointment_time TIMESTAMP NOT NULL, "
          + "advisor_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, intention_level VARCHAR(16) NULL)");
      st.execute("CREATE TABLE viewing_resource_relation ("
          + "tenant_id BIGINT NOT NULL, viewing_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL)");
      st.execute("CREATE TABLE quotation ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, quotation_no VARCHAR(64) NOT NULL, "
          + "customer_id BIGINT NOT NULL, opportunity_id BIGINT NOT NULL, current_version_no INT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE quotation_version ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, quotation_id BIGINT NOT NULL, version_no INT NOT NULL, "
          + "currency CHAR(3) NOT NULL, valid_from DATE NULL, valid_until DATE NULL, "
          + "total_amount DECIMAL(18,2) NOT NULL, deposit_amount DECIMAL(18,2) NOT NULL)");
      st.execute("INSERT INTO quotation VALUES (301, 10, 'QT-301', 501, 601, 2, 'SENT')");
      st.execute("INSERT INTO quotation_version VALUES (402, 10, 301, 2, 'CNY', DATE '2026-12-01', DATE '2026-12-31', 12000.00, 3000.00)");
    }

    AppCrmV1Controller controller = new AppCrmV1Controller(ds);

    TenantContext t10 = new TenantContext(10L, 100L, 501L);
    TenantContext otherSameTenant = new TenantContext(10L, 101L, 999L);
    TenantContext t20 = new TenantContext(20L, 200L, 502L);
    ResponseEntity<Map<String, Object>> created = controller.createViewing(
        t10,
        new AppCrmV1Controller.CreateViewingReq(501L, 601L, Instant.parse("2026-12-22T02:00:00Z"), 9L, "HIGH", List.of(701L)),
        "t1");
    assertEquals(HttpStatus.OK, created.getStatusCode());
    assertEquals("0", created.getBody().get("code"));

    ResponseEntity<Map<String, Object>> listed = controller.listMyViewings(t10, "t2");
    assertEquals(HttpStatus.OK, listed.getStatusCode());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> rows = (List<Map<String, Object>>) listed.getBody().get("data");
    assertEquals(1, rows.size());

    ResponseEntity<Map<String, Object>> qt = controller.getQuotation(t10, 301L, "t3");
    assertEquals(HttpStatus.OK, qt.getStatusCode());
    @SuppressWarnings("unchecked")
    Map<String, Object> qData = (Map<String, Object>) qt.getBody().get("data");
    assertEquals("QT-301", qData.get("quotationNo"));

    assertEquals(HttpStatus.NOT_FOUND, controller.getQuotation(t20, 301L, "t4").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.getQuotation(otherSameTenant, 301L, "t5").getStatusCode());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> otherViewings = (List<Map<String, Object>>) controller.listMyViewings(otherSameTenant, "t6").getBody().get("data");
    assertEquals(0, otherViewings.size());
  }
}
