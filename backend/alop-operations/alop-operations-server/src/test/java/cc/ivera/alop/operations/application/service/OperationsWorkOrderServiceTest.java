package cc.ivera.alop.operations.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class OperationsWorkOrderServiceTest {

  @Test
  void createsAndCompletesTenantWorkOrder() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:ops_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE operation_work_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, work_order_no VARCHAR(64) NOT NULL, work_order_type VARCHAR(32) NOT NULL, resource_unit_id BIGINT NULL, priority VARCHAR(16) NOT NULL, status VARCHAR(32) NOT NULL, assignee_id BIGINT NULL, sla_due_at TIMESTAMP NULL, description VARCHAR(512) NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
    }
    OperationsWorkOrderService svc = new OperationsWorkOrderService(ds, new AtomicLong(100L)::incrementAndGet);
    long id = svc.createWorkOrder(10L, "WO-001", "REPAIR", 900L, "HIGH", Instant.now().plusSeconds(3600), "AC leak");
    assertEquals("OPEN", svc.findStatus(10L, id));
    svc.assignAndComplete(10L, id, 42L);
    assertEquals("COMPLETED", svc.findStatus(10L, id));
  }
}
