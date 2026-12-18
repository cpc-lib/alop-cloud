package com.company.alop.operations.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.operations.application.service.OperationsWorkOrderService;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AppWorkOrderV1ControllerTest {

  @Test
  void createsListsAndFetchesWorkOrderScopedByTenant() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_wo_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE operation_work_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, work_order_no VARCHAR(64) NOT NULL, work_order_type VARCHAR(32) NOT NULL, resource_unit_id BIGINT NULL, priority VARCHAR(16) NOT NULL, status VARCHAR(32) NOT NULL, assignee_id BIGINT NULL, sla_due_at TIMESTAMP NULL, description VARCHAR(512) NULL)");
    }

    OperationsWorkOrderService service = new OperationsWorkOrderService(ds, new AtomicLong(500L)::incrementAndGet);
    AppWorkOrderV1Controller controller = new AppWorkOrderV1Controller(service, ds);

    ResponseEntity<Map<String, Object>> created = controller.createWorkOrder(
        null, 10L,
        new AppWorkOrderV1Controller.AppCreateWorkOrderReq(
            "WO-APP-01", "REPAIR", 701L, "HIGH", Instant.now().plusSeconds(3600), "Light bulb replacement"),
        "t1");
    assertEquals(HttpStatus.OK, created.getStatusCode());
    @SuppressWarnings("unchecked")
    Map<String, Object> cData = (Map<String, Object>) created.getBody().get("data");
    long woId = ((Number) cData.get("workOrderId")).longValue();

    ResponseEntity<Map<String, Object>> list = controller.listMyWorkOrders(null, 10L, "t2");
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> rows = (List<Map<String, Object>>) list.getBody().get("data");
    assertEquals(1, rows.size());

    assertEquals(HttpStatus.OK, controller.getMyWorkOrder(null, 10L, woId, "t3").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.getMyWorkOrder(null, 20L, woId, "t4").getStatusCode());
  }
}
