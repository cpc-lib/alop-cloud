package com.company.alop.organization.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.organization.domain.policy.DataScopeType;
import com.company.alop.organization.infrastructure.persistence.repository.JdbcOrganizationRepository;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class OrganizationDataScopeServiceTest {

  @Test
  void evaluatesOrgSubtreeTeamResponsibilityAndResourceAclWithTenantIsolation() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:org_scope_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE organization_unit (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, parent_id BIGINT NULL, org_code VARCHAR(64) NOT NULL, org_name VARCHAR(128) NOT NULL, org_type VARCHAR(32) NOT NULL, path VARCHAR(1024) NOT NULL, level_no INT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE management_team (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, team_code VARCHAR(64) NOT NULL, team_name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE management_team_member (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, team_id BIGINT NOT NULL, membership_id BIGINT NOT NULL, role_code VARCHAR(64) NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE team_resource_relation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, team_id BIGINT NOT NULL, resource_type VARCHAR(32) NOT NULL, resource_id BIGINT NOT NULL, relation_type VARCHAR(32) NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL)");
      st.execute("CREATE TABLE resource_acl (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, principal_type VARCHAR(32) NOT NULL, principal_id BIGINT NOT NULL, resource_type VARCHAR(32) NOT NULL, resource_id BIGINT NOT NULL, permission_code VARCHAR(128) NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL)");
      st.execute("CREATE TABLE ownership_history (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, old_owner_id BIGINT NULL, new_owner_id BIGINT NULL, reason VARCHAR(512) NULL, changed_by BIGINT NOT NULL, changed_at TIMESTAMP NOT NULL)");
    }

    AtomicLong ids = new AtomicLong(100L);
    OrganizationDataScopeService service = new OrganizationDataScopeService(
        new JdbcOrganizationRepository(ds), ids::incrementAndGet);

    JdbcOrganizationRepository.OrgUnit hq = service.createOrganizationUnit(10L, null, "HQ", "Headquarters", "COMPANY");
    JdbcOrganizationRepository.OrgUnit east = service.createOrganizationUnit(10L, hq.id(), "EAST", "East Region", "REGION");
    JdbcOrganizationRepository.OrgUnit west = service.createOrganizationUnit(10L, hq.id(), "WEST", "West Region", "REGION");
    assertEquals(1, hq.levelNo());
    assertEquals(2, east.levelNo());
    assertEquals(hq.path() + "/" + east.id(), east.path());
    assertEquals(3, service.listOrganizationTree(10L).size());

    Instant now = Instant.now();
    // ORG_AND_SUB allows HQ to access EAST, denies EAST accessing WEST
    assertTrue(service.canAccessResource(10L, 1L, hq.id(), DataScopeType.ORG_AND_SUB, "ASSET", 900L, east.id(), "asset:read", now));
    assertFalse(service.canAccessResource(10L, 1L, east.id(), DataScopeType.ORG_AND_SUB, "ASSET", 900L, west.id(), "asset:read", now));

    // TEAM scope grants access via active management_team_member + team_resource_relation
    long teamId = service.createManagementTeam(10L, "OPS-EAST", "East Ops Team");
    service.addTeamMember(10L, teamId, 50L, "MANAGER", now.minusSeconds(60), now.plusSeconds(3600));
    service.assignTeamResource(10L, teamId, "ASSET", 901L, "PRIMARY", now.minusSeconds(60), null);
    assertTrue(service.canAccessResource(10L, 50L, east.id(), DataScopeType.TEAM, "ASSET", 901L, west.id(), "asset:read", now));
    assertFalse(service.canAccessResource(20L, 50L, east.id(), DataScopeType.TEAM, "ASSET", 901L, west.id(), "asset:read", now));

    // ResourceACL grants explicit permission even under SELF scope
    service.grantResourceAcl(10L, "MEMBERSHIP", 51L, "ASSET", 902L, "asset:read", now.minusSeconds(60), now.plusSeconds(3600));
    assertTrue(service.canAccessResource(10L, 51L, null, DataScopeType.SELF, "ASSET", 902L, west.id(), "asset:read", now));
    assertFalse(service.canAccessResource(10L, 51L, null, DataScopeType.SELF, "ASSET", 902L, west.id(), "asset:write", now));

    service.recordOwnershipChange(10L, "ASSET", 902L, 50L, 51L, "transfer", 1L, now);
  }
}
