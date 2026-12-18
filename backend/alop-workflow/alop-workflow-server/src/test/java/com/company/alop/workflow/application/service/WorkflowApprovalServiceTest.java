package com.company.alop.workflow.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.PermissionDataScopeInterceptor;
import com.company.alop.workflow.interfaces.rest.WorkflowV1Controller;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class WorkflowApprovalServiceTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void enforcesAllowlistOptimisticCasIsolationAndRbac() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:wf_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE workflow_instance (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, instance_id VARCHAR(128) NOT NULL, process_key VARCHAR(128) NOT NULL, process_version INT NOT NULL, business_type VARCHAR(64) NOT NULL, business_id BIGINT NOT NULL, starter_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, variables_json TEXT NOT NULL, version INT NOT NULL, started_at TIMESTAMP NOT NULL, completed_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE workflow_task (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, workflow_instance_id BIGINT NOT NULL, task_key VARCHAR(64) NOT NULL, task_name VARCHAR(128) NOT NULL, assignee_role VARCHAR(64) NOT NULL, assignee_id BIGINT NULL, status VARCHAR(32) NOT NULL, decision VARCHAR(32) NULL, comment VARCHAR(512) NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, completed_at TIMESTAMP NULL)");
    }

    AtomicLong ids = new AtomicLong(800L);
    WorkflowApprovalService service = new WorkflowApprovalService(ds, ids::incrementAndGet, Clock.systemUTC());

    assertThrows(BusinessException.class, () -> service.startProcess(
        10L, 1L, "unknown-process", 1, "ASSET", 101L, "HIGH", null, null));

    var started = service.startProcess(
        10L, 1L, "asset-entry-approval", 1, "ASSET", 101L, "HIGH", "LOW", "AAA");
    assertEquals("RUNNING", started.instance().status());
    assertEquals(1, service.listPendingTasks(10L).size());

    // Wrong version -> 409 OPTIMISTIC_LOCK_CONFLICT; cross-tenant -> 403 TENANT_ACCESS_DENIED
    assertThrows(BusinessException.class, () -> service.completeTask(
        10L, 2L, started.initialTask().id(), "APPROVED", "ok", 99));
    assertThrows(BusinessException.class, () -> service.completeTask(
        20L, 2L, started.initialTask().id(), "APPROVED", "ok", 0));

    var done = service.completeTask(10L, 2L, started.initialTask().id(), "APPROVED", "LGTM", 0);
    assertEquals("APPROVED", done.status());
    assertEquals(0, service.listPendingTasks(10L).size());
    assertEquals("APPROVED", service.findInstanceByBusiness(10L, "ASSET", 101L).orElseThrow().status());

    // RBAC interceptor blocks user without 'asset:approve' from completing a task
    MockMvc mvc = MockMvcBuilders.standaloneSetup(new WorkflowV1Controller(service))
        .addInterceptors(new PermissionDataScopeInterceptor())
        .build();
    mvc.perform(post("/api/admin/v1/workflow/tasks/" + started.initialTask().id() + "/complete")
            .contentType(MediaType.APPLICATION_JSON)
            .requestAttr(PermissionDataScopeInterceptor.TENANT_CONTEXT_ATTRIBUTE, new TenantContext(10L, 2L, 1L))
            .requestAttr(PermissionDataScopeInterceptor.PERMISSIONS_ATTRIBUTE, Set.of("asset:view"))
            .content(mapper.writeValueAsString(new WorkflowV1Controller.CompleteTaskReq("APPROVED", "ok", 0))))
        .andExpect(status().isForbidden());
  }
}
