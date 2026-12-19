package com.company.alop.asset.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.framework.common.tenant.TenantContext;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AppResourceV1ControllerTest {

  @Test
  void listsRentableResourcesAndFetchesDetailScopedByTenant() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_res_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE resource_unit ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, space_id BIGINT NULL, "
          + "resource_code VARCHAR(64) NOT NULL, resource_name VARCHAR(128) NOT NULL, resource_type VARCHAR(32) NOT NULL, "
          + "area DECIMAL(12,2) NULL, capacity INT NULL, rentable TINYINT NOT NULL DEFAULT 1, sellable TINYINT NOT NULL DEFAULT 0, "
          + "physical_status VARCHAR(32) NOT NULL, sale_status VARCHAR(32) NOT NULL, deleted TINYINT NOT NULL DEFAULT 0)");
      st.execute("INSERT INTO resource_unit VALUES "
          + "(701, 10, 1, 2, 'ROOM-101', 'Suite 101', 'OFFICE_UNIT', 120.00, 12, 1, 0, 'READY', 'AVAILABLE', 0),"
          + "(702, 20, 1, 2, 'ROOM-201', 'Other Tenant', 'OFFICE_UNIT', 90.00, 8, 1, 0, 'READY', 'AVAILABLE', 0)");
    }

    AppResourceV1Controller controller = new AppResourceV1Controller(ds);

    TenantContext t10 = new TenantContext(10L, 100L, 501L);
    ResponseEntity<Map<String, Object>> listResp = controller.listResources(
        t10, null, null, null, "Suite", 1, 20, "trace-res-1");
    assertEquals(HttpStatus.OK, listResp.getStatusCode());
    assertEquals("0", listResp.getBody().get("code"));
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) listResp.getBody().get("data");
    assertEquals(1, items.size());
    assertEquals("ROOM-101", items.get(0).get("resourceCode"));

    ResponseEntity<Map<String, Object>> missResp = controller.getResource(t10, 702L, "trace-res-2");
    assertEquals(HttpStatus.NOT_FOUND, missResp.getStatusCode());
    assertEquals("RESOURCE_NOT_FOUND", missResp.getBody().get("code"));
  }
}
