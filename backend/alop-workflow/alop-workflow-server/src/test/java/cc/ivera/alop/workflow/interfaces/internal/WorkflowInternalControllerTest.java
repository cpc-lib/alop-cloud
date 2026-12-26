package cc.ivera.alop.workflow.interfaces.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.workflow.application.service.WorkflowApprovalService;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class WorkflowInternalControllerTest {

  private static WorkflowApprovalService newService() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:wf_int_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE workflow_instance (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, instance_id VARCHAR(128) NOT NULL, process_key VARCHAR(128) NOT NULL, process_version INT NOT NULL, business_type VARCHAR(64) NOT NULL, business_id BIGINT NOT NULL, starter_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, variables_json TEXT NOT NULL, version INT NOT NULL, started_at TIMESTAMP NOT NULL, completed_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE workflow_task (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, workflow_instance_id BIGINT NOT NULL, task_key VARCHAR(64) NOT NULL, task_name VARCHAR(128) NOT NULL, assignee_role VARCHAR(64) NOT NULL, assignee_id BIGINT NULL, status VARCHAR(32) NOT NULL, decision VARCHAR(32) NULL, comment VARCHAR(512) NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, completed_at TIMESTAMP NULL)");
    }
    return new WorkflowApprovalService(ds, new AtomicLong(900L)::incrementAndGet, Clock.systemUTC());
  }

  @Test
  void failsClosedOnMissingOrInvalidToken() throws Exception {
    WorkflowApprovalService svc = newService();
    var req = new WorkflowInternalController.InternalStartProcessReq(
        100L, 1001L, "agreement-approval", 1, "AGREEMENT", 501L, "HIGH", "LOW", "A");

    WorkflowInternalController unconfigured = new WorkflowInternalController(svc, "");
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
        unconfigured.startProcess("any", req, "t1").getStatusCode());

    WorkflowInternalController secured = new WorkflowInternalController(svc, "wf-secret");
    assertEquals(HttpStatus.FORBIDDEN,
        secured.startProcess("wrong-token", req, "t2").getStatusCode());
  }

  @Test
  void supportsAllFiveUnifiedApprovalProcessKeysWithCompactVariables() throws Exception {
    WorkflowApprovalService svc = newService();
    WorkflowInternalController controller = new WorkflowInternalController(svc, "wf-secret");

    record Scenario(String processKey, String businessType, long businessId, String amountLevel) {}
    List<Scenario> scenarios = List.of(
        new Scenario("agreement-approval", "AGREEMENT", 101L, "HIGH"),
        new Scenario("hr-leave-approval", "HR_LEAVE", 201L, "LONG"),
        new Scenario("work-order-quote-approval", "WORK_ORDER_CHARGE", 301L, "NORMAL"),
        new Scenario("withdraw-dual-approval", "WITHDRAW_ORDER", 401L, "HIGH"),
        new Scenario("lease-settlement-approval", "LEASE_SETTLEMENT", 501L, "HIGH"));

    for (Scenario s : scenarios) {
      var started = controller.startProcess(
          "wf-secret",
          new WorkflowInternalController.InternalStartProcessReq(
              100L, 1001L, s.processKey(), 1, s.businessType(), s.businessId(), s.amountLevel(), null, null),
          "trace-" + s.businessId());
      assertEquals(HttpStatus.OK, started.getStatusCode());
      assertEquals("RUNNING", started.getBody().data().instance().status());

      var lookup = controller.getInstanceByBusiness(
          "wf-secret", 100L, s.businessType(), s.businessId(), "trace-q-" + s.businessId());
      assertEquals(HttpStatus.OK, lookup.getStatusCode());
      assertEquals(s.processKey(), lookup.getBody().data().processKey());

      var completed = controller.completeTask(
          "wf-secret",
          started.getBody().data().initialTask().id(),
          new WorkflowInternalController.InternalCompleteTaskReq(100L, 1002L, "APPROVED", "OK", 0),
          "trace-c-" + s.businessId());
      assertEquals(HttpStatus.OK, completed.getStatusCode());
      assertEquals("APPROVED", completed.getBody().data().status());
    }
  }
}
