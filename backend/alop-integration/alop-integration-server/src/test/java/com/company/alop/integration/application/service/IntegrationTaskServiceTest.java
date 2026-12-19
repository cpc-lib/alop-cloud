package com.company.alop.integration.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.datascope.DataScopeType;
import com.company.alop.framework.datascope.PermissionDataScopeInterceptor;
import com.company.alop.integration.interfaces.rest.IntegrationV1Controller;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class IntegrationTaskServiceTest {

  @Test
  void enforcesStateMachineTransitionsImmutableAuditTenantIsolationAndRbac() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:integ_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE integration_task (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, task_type VARCHAR(64) NOT NULL, business_type VARCHAR(32) NULL, business_id BIGINT NULL, event_id VARCHAR(64) NULL, trace_id VARCHAR(128) NULL, status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, last_error_code VARCHAR(128) NULL, last_error_message TEXT NULL, owner_user_id BIGINT NULL, manual_required TINYINT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot TEXT NULL, after_snapshot TEXT NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE export_task (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, task_no VARCHAR(64) NOT NULL, export_type VARCHAR(64) NOT NULL, request_json TEXT NOT NULL, status VARCHAR(32) NOT NULL, file_id BIGINT NULL, created_by BIGINT NOT NULL, created_at TIMESTAMP NOT NULL, completed_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE import_task (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, task_no VARCHAR(64) NOT NULL, import_type VARCHAR(64) NOT NULL, source_file_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, total_rows BIGINT NOT NULL DEFAULT 0, success_rows BIGINT NOT NULL DEFAULT 0, failed_rows BIGINT NOT NULL DEFAULT 0, created_by BIGINT NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO integration_task (id, tenant_id, task_type, business_type, business_id, event_id, status, retry_count, last_error_code, created_at, updated_at) VALUES (501, 10, 'OUTBOX_DELIVERY', 'AGREEMENT', 88, 'evt-1', 'OPEN', 0, 'TIMEOUT', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }

    AtomicLong ids = new AtomicLong(900L);
    IntegrationTaskService service = new IntegrationTaskService(ds, ids::incrementAndGet, Clock.systemUTC());

    // Invalid direct OPEN -> RESOLVED transition rejected
    assertThrows(BusinessException.class, () -> service.resolveTask(10L, 1L, 501L, "skip", "tr-1"));
    // Cross-tenant denied
    assertThrows(BusinessException.class, () -> service.retryTask(20L, 2L, 501L, "steal", "tr-2"));

    // OPEN -> RETRYING -> WAITING_MANUAL -> RETRYING -> RESOLVED
    var retrying = service.retryTask(10L, 1L, 501L, "first_retry", "tr-3");
    assertEquals("RETRYING", retrying.status());
    assertEquals(1, retrying.retryCount());

    var manual = service.markManualRequired(10L, 1L, 501L, "BANK_REJECTED", "Account mismatch", "tr-4");
    assertEquals("WAITING_MANUAL", manual.status());

    var retryAgain = service.retryTask(10L, 1L, 501L, "fixed_account", "tr-5");
    assertEquals("RETRYING", retryAgain.status());
    assertEquals(2, retryAgain.retryCount());

    var resolved = service.resolveTask(10L, 1L, 501L, "settled", "tr-6");
    assertEquals("RESOLVED", resolved.status());
    assertEquals(4, service.listAuditTrail(10L, "INTEGRATION_TASK", 501L).size());

    // Async export & import task creation
    assertEquals("PENDING", service.createExport(10L, 1L, "EXP-1", "BILLS_CSV", "{}", "tr-7").status());
    assertEquals("PENDING", service.createImport(10L, 1L, "IMP-1", "METERS_XLSX", 701L, "tr-8").status());

    // RBAC interceptor enforces 'audit:view' on GET /audits
    MockMvc mvc = MockMvcBuilders.standaloneSetup(new IntegrationV1Controller(service))
        .addInterceptors(new PermissionDataScopeInterceptor())
        .build();
    mvc.perform(get("/api/admin/v1/integration/audits")
            .param("businessType", "INTEGRATION_TASK")
            .param("businessId", "501")
            .requestAttr(PermissionDataScopeInterceptor.TENANT_CONTEXT_ATTRIBUTE, new TenantContext(10L, 2L, 1L))
            .requestAttr(PermissionDataScopeInterceptor.PERMISSIONS_ATTRIBUTE, Set.of("asset:view")))
        .andExpect(status().isForbidden());

    // DataScope row-level isolation on integration_task.owner_user_id
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("UPDATE integration_task SET owner_user_id = 1 WHERE id = 501");
    }
    try {
      DataScopeContextHolder.set(new DataScopeContext(10L, 2L, 1L, null, DataScopeType.SELF, "INTEGRATION_TASK", Set.of()));
      assertEquals(1, service.listTasks(10L, null).size());
      DataScopeContextHolder.set(new DataScopeContext(10L, 3L, 2L, null, DataScopeType.SELF, "INTEGRATION_TASK", Set.of()));
      assertEquals(0, service.listTasks(10L, null).size());
      DataScopeContextHolder.set(new DataScopeContext(10L, 3L, 2L, null, DataScopeType.TEAM, "INTEGRATION_TASK", Set.of()));
      assertEquals(0, service.listTasks(10L, null).size());
      DataScopeContextHolder.set(new DataScopeContext(10L, 3L, 2L, null, DataScopeType.ALL, "INTEGRATION_TASK", Set.of()));
      assertEquals(1, service.listTasks(10L, null).size());
    } finally {
      DataScopeContextHolder.clear();
    }
  }
}
