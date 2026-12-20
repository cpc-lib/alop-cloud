package com.company.alop.iam.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcAuthRepository;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcTenantRbacRepository;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class TenantRbacServiceTest {

  @Test
  void enforcesTenantIsolationPermissionsAndOptimisticCas() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:iam_rbac_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE platform_user (id BIGINT PRIMARY KEY, username VARCHAR(128) NOT NULL, password_hash VARCHAR(255) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE tenant_user_membership (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, user_id BIGINT NOT NULL, display_name VARCHAR(128), primary_org_id BIGINT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE role (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, role_code VARCHAR(64) NOT NULL, role_name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, risk_level INT NOT NULL DEFAULT 1)");
      st.execute("CREATE TABLE permission (id BIGINT PRIMARY KEY, permission_code VARCHAR(128) NOT NULL, permission_name VARCHAR(128) NOT NULL, module_code VARCHAR(64) NOT NULL)");
      st.execute("CREATE TABLE role_permission (role_id BIGINT NOT NULL, permission_id BIGINT NOT NULL)");
      st.execute("CREATE TABLE user_role (tenant_id BIGINT NOT NULL, membership_id BIGINT NOT NULL, role_id BIGINT NOT NULL)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot JSON NULL, after_snapshot JSON NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");

      st.execute("INSERT INTO platform_user VALUES (1, 'admin', '$2a$10$dummy', 'ACTIVE')");
      st.execute("INSERT INTO tenant_user_membership VALUES (10, 100, 1, 'Admin', NULL, 'ACTIVE', 0)");
      st.execute("INSERT INTO role VALUES (20, 100, 'TENANT_ADMIN', 'Admin Role', 'ACTIVE', 1)");
      st.execute("INSERT INTO permission VALUES (1, 'iam:user:read', 'Read', 'iam'), (2, 'iam:user:create', 'Create', 'iam'), (3, 'iam:user:update', 'Update', 'iam'), (4, 'iam:user:disable', 'Disable', 'iam'), (5, 'iam:role:read', 'RoleRead', 'iam'), (6, 'iam:role:create', 'RoleCreate', 'iam'), (7, 'iam:role:update', 'RoleUpdate', 'iam'), (8, 'iam:permission:read', 'PermRead', 'iam')");
      st.execute("INSERT INTO role_permission VALUES (20,1),(20,2),(20,3),(20,4),(20,5),(20,6),(20,7),(20,8)");
      st.execute("INSERT INTO user_role VALUES (100, 10, 20)");
    }

    AtomicLong ids = new AtomicLong(1000L);
    TenantRbacService service = new TenantRbacService(
        new JdbcTenantRbacRepository(ds),
        new JdbcAuthRepository(ds),
        new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4),
        ids::incrementAndGet,
        ds,
        new JdbcAuditLogWriter(ids::incrementAndGet));

    TenantContext adminA = new TenantContext(100L, 10L, 1L);
    TenantContext unauthorized = new TenantContext(200L, 99L, 2L);

    // Unauthorized caller rejected
    assertThrows(BusinessException.class, () -> service.listUsers(unauthorized, null, null, 1, 20));

    // Create role + user in tenant 100
    long roleId = service.createRole(adminA, "OPS", "Operations", List.of(1L));
    long userId = service.createUser(adminA, "bob_ops", "Bob Ops", "StrongPass#1", List.of(roleId), 55L);
    assertEquals(2, service.listUsers(adminA, null, "ACTIVE", 1, 20).size());
    assertEquals("Bob Ops", service.getUser(adminA, userId).displayName());

    // Optimistic CAS conflict on stale version
    assertThrows(BusinessException.class, () -> service.disableUser(adminA, userId, "offboard", 99));
    service.disableUser(adminA, userId, "offboard", 0);
    assertEquals("DISABLED", service.getUser(adminA, userId).status());

    // Permission tree grouped by module
    assertEquals(1, service.getPermissionTree(adminA).size());
    assertTrue(service.listRoles(adminA).stream().anyMatch(r -> "OPS".equals(r.roleCode())));

    // Audit trail captures RBAC mutations without leaking passwords
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery(
             "SELECT action, CAST(after_snapshot AS VARCHAR) FROM audit_log WHERE tenant_id = 100")) {
      int count = 0;
      while (rs.next()) {
        count++;
        String after = rs.getString(2);
        assertTrue(after == null || (!after.contains("StrongPass#1") && !after.contains("$2a$")));
      }
      assertEquals(3, count);
    }
  }
}
