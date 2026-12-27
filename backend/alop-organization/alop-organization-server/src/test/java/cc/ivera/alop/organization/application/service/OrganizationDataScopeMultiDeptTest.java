package cc.ivera.alop.organization.application.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.organization.application.service.MembershipDepartmentService.DeptAssignment;
import cc.ivera.alop.organization.domain.policy.DataScopeType;
import cc.ivera.alop.organization.infrastructure.persistence.mapper.MembershipDepartmentMapper;
import cc.ivera.alop.organization.infrastructure.persistence.mapper.OrganizationMapper;
import cc.ivera.alop.organization.infrastructure.persistence.repository.JdbcOrganizationRepository;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrganizationDataScopeMultiDeptTest {

  private static final AtomicLong DB_SEQ = new AtomicLong(1);
  private final AtomicLong ids = new AtomicLong(1000L);
  private OrganizationDataScopeService scopeService;
  private MembershipDepartmentService memDeptService;

  @BeforeEach
  void setUp() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:org_ds_" + DB_SEQ.incrementAndGet() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
    ds.setUser("sa");
    ds.setPassword("");
    try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
      s.execute("CREATE TABLE organization_unit (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, parent_id BIGINT NULL, org_code VARCHAR(64) NOT NULL, org_name VARCHAR(128) NOT NULL, org_type VARCHAR(32) NOT NULL, path VARCHAR(1024) NOT NULL, level_no INT NOT NULL, status VARCHAR(32) NOT NULL)");
      s.execute("CREATE TABLE management_team (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, team_code VARCHAR(64) NOT NULL, team_name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL)");
      s.execute("CREATE TABLE management_team_member (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, team_id BIGINT NOT NULL, membership_id BIGINT NOT NULL, role_code VARCHAR(64) NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, status VARCHAR(32) NOT NULL)");
      s.execute("CREATE TABLE team_resource_relation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, team_id BIGINT NOT NULL, resource_type VARCHAR(32) NOT NULL, resource_id BIGINT NOT NULL, relation_type VARCHAR(32) NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL)");
      s.execute("CREATE TABLE resource_acl (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, principal_type VARCHAR(32) NOT NULL, principal_id BIGINT NOT NULL, resource_type VARCHAR(32) NOT NULL, resource_id BIGINT NOT NULL, permission_code VARCHAR(128) NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL)");
      s.execute("CREATE TABLE membership_department_rel (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, membership_id BIGINT NOT NULL, org_id BIGINT NOT NULL, is_primary TINYINT(1) NOT NULL DEFAULT 0, title VARCHAR(64) NULL, status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE', created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }
    SqlSessionFactory orgSsf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(OrganizationMapper.class), List.of("mapper/OrganizationMapper.xml"));
    SqlSessionFactory relSsf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(MembershipDepartmentMapper.class), List.of("mapper/MembershipDepartmentMapper.xml"));
    JdbcOrganizationRepository repo = new JdbcOrganizationRepository(orgSsf);
    memDeptService = new MembershipDepartmentService(
        relSsf, ids::incrementAndGet, Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC));
    scopeService = new OrganizationDataScopeService(repo, ids::incrementAndGet, memDeptService);
  }

  @Test
  void orgOnlyAndOrgAndSub_mergeSecondaryDepartmentsFromMembershipDeptRel() throws Exception {
    var hq = scopeService.createOrganizationUnit(100L, null, "HQ", "总部", "COMPANY");
    var ops = scopeService.createOrganizationUnit(100L, hq.id(), "OPS", "资产运营部", "DEPARTMENT");
    var sales = scopeService.createOrganizationUnit(100L, hq.id(), "SALES", "招商租赁部", "DEPARTMENT");
    var salesSub = scopeService.createOrganizationUnit(100L, sales.id(), "SALES-EAST", "华东招商组", "DEPARTMENT");
    var fin = scopeService.createOrganizationUnit(100L, hq.id(), "FIN", "财务部", "DEPARTMENT");

    // Member 5013: primary=OPS, secondary=SALES
    memDeptService.replaceDepartments(100L, 5013L, List.of(
        new DeptAssignment(ops.id(), true, "主管"),
        new DeptAssignment(sales.id(), false, "兼职招商")));

    Instant now = Instant.parse("2026-12-26T00:00:00Z");

    // ORG_ONLY merges OPS + SALES, excludes FIN & SALES-EAST
    var only = scopeService.resolveScopeTargets(100L, 5013L, ops.id(), DataScopeType.ORG_ONLY, now);
    assertTrue(only.allowedOrgIds().contains(ops.id()));
    assertTrue(only.allowedOrgIds().contains(sales.id()));
    assertFalse(only.allowedOrgIds().contains(fin.id()));
    assertFalse(only.allowedOrgIds().contains(salesSub.id()));

    // ORG_AND_SUB includes SALES subtree (SALES-EAST) as well!
    var sub = scopeService.resolveScopeTargets(100L, 5013L, ops.id(), DataScopeType.ORG_AND_SUB, now);
    assertTrue(sub.allowedOrgIds().contains(salesSub.id()));
    assertFalse(sub.allowedOrgIds().contains(fin.id()));

    assertTrue(scopeService.canAccessResource(
        100L, 5013L, ops.id(), DataScopeType.ORG_AND_SUB, "ASSET", 99L, salesSub.id(), "asset:view", now));
    assertFalse(scopeService.canAccessResource(
        100L, 5013L, ops.id(), DataScopeType.ORG_AND_SUB, "ASSET", 99L, fin.id(), "asset:view", now));
  }
}
