package com.company.alop.organization.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.organization.application.service.OrganizationDataScopeService;
import com.company.alop.organization.infrastructure.persistence.repository.JdbcOrganizationRepository;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class OrganizationInternalControllerTest {

  @Test
  void resolvesOrgSubtreeAndActiveTeamsWithFailClosedInternalToken() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:org_int_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE organization_unit (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, parent_id BIGINT NULL, org_code VARCHAR(64) NOT NULL, org_name VARCHAR(128) NOT NULL, org_type VARCHAR(32) NOT NULL, path VARCHAR(1024) NOT NULL, level_no INT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE management_team (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, team_code VARCHAR(64) NOT NULL, team_name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE management_team_member (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, team_id BIGINT NOT NULL, membership_id BIGINT NOT NULL, role_code VARCHAR(64) NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, status VARCHAR(32) NOT NULL)");
    }

    Instant now = Instant.parse("2026-12-19T12:00:00Z");
    OrganizationDataScopeService service = new OrganizationDataScopeService(
        new JdbcOrganizationRepository(ds), new AtomicLong(200L)::incrementAndGet);
    var hq = service.createOrganizationUnit(10L, null, "HQ", "HQ", "COMPANY");
    var east = service.createOrganizationUnit(10L, hq.id(), "EAST", "East", "REGION");
    long activeTeam = service.createManagementTeam(10L, "T1", "Active Team");
    long expiredTeam = service.createManagementTeam(10L, "T2", "Expired Team");
    service.addTeamMember(10L, activeTeam, 50L, "MEMBER", now.minusSeconds(60), now.plusSeconds(3600));
    service.addTeamMember(10L, expiredTeam, 50L, "MEMBER", now.minusSeconds(7200), now.minusSeconds(60));

    OrganizationInternalController unconfigured = new OrganizationInternalController(service, "", Clock.fixed(now, java.time.ZoneOffset.UTC));
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unconfigured.resolveDataScope(
        "t", new OrganizationInternalController.ResolveDataScopeRequest(10L, 50L, hq.id(), "ORG_AND_SUB")).getStatusCode());

    OrganizationInternalController controller = new OrganizationInternalController(service, "org-secret", Clock.fixed(now, java.time.ZoneOffset.UTC));
    assertEquals(HttpStatus.FORBIDDEN, controller.resolveDataScope(
        "bad", new OrganizationInternalController.ResolveDataScopeRequest(10L, 50L, hq.id(), "ORG_AND_SUB")).getStatusCode());
    assertEquals(HttpStatus.BAD_REQUEST, controller.resolveDataScope(
        "org-secret", new OrganizationInternalController.ResolveDataScopeRequest(10L, 50L, hq.id(), "INVALID")).getStatusCode());

    var orgResp = controller.resolveDataScope(
        "org-secret", new OrganizationInternalController.ResolveDataScopeRequest(10L, 50L, hq.id(), "ORG_AND_SUB"));
    assertEquals(HttpStatus.OK, orgResp.getStatusCode());
    @SuppressWarnings("unchecked")
    List<Long> orgIds = (List<Long>) orgResp.getBody().get("allowedOrgIds");
    assertEquals(2, orgIds.size());
    assertTrue(orgIds.containsAll(List.of(hq.id(), east.id())));

    var teamResp = controller.resolveDataScope(
        "org-secret", new OrganizationInternalController.ResolveDataScopeRequest(10L, 50L, null, "TEAM"));
    assertEquals(HttpStatus.OK, teamResp.getStatusCode());
    @SuppressWarnings("unchecked")
    List<Long> teamIds = (List<Long>) teamResp.getBody().get("allowedTeamIds");
    assertEquals(List.of(activeTeam), teamIds);
  }
}
