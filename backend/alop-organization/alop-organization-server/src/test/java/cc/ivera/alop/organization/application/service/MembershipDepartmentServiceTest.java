package cc.ivera.alop.organization.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.organization.application.service.MembershipDepartmentService.DeptAssignment;
import cc.ivera.alop.organization.application.service.MembershipDepartmentService.MembershipDepartmentView;
import cc.ivera.alop.organization.infrastructure.persistence.mapper.MembershipDepartmentMapper;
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

class MembershipDepartmentServiceTest {

  private static final AtomicLong DB_SEQ = new AtomicLong(1);
  private final AtomicLong ids = new AtomicLong(1000L);
  private MembershipDepartmentService service;

  @BeforeEach
  void setUp() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:mem_dept_" + DB_SEQ.incrementAndGet() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
    ds.setUser("sa");
    ds.setPassword("");
    try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
      s.execute("""
          CREATE TABLE membership_department_rel (
            id BIGINT NOT NULL PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            membership_id BIGINT NOT NULL,
            org_id BIGINT NOT NULL,
            is_primary TINYINT(1) NOT NULL DEFAULT 0,
            title VARCHAR(64) NULL,
            status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
            created_at TIMESTAMP NOT NULL,
            updated_at TIMESTAMP NOT NULL,
            UNIQUE KEY uk_mem_dept (tenant_id, membership_id, org_id)
          )
          """);
    }
    SqlSessionFactory ssf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(MembershipDepartmentMapper.class), List.of("mapper/MembershipDepartmentMapper.xml"));
    service = new MembershipDepartmentService(
        ssf, ids::incrementAndGet, Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC));
  }

  @Test
  void replaceDepartments_supportsMultipleDeptsAndEnforcesSinglePrimary() {
    List<MembershipDepartmentView> saved = service.replaceDepartments(100L, 5001L, List.of(
        new DeptAssignment(6001L, true, "负责人"),
        new DeptAssignment(6005L, true, "兼职招商"),
        new DeptAssignment(6002L, false, "运营支持"),
        new DeptAssignment(6005L, false, "重复忽略")));

    assertEquals(3, saved.size());
    assertEquals(6001L, saved.get(0).orgId());
    assertTrue(saved.get(0).isPrimary());
    assertFalse(saved.get(1).isPrimary());
    assertFalse(saved.get(2).isPrimary());

    assertEquals(1, service.listMembersByOrg(100L, 6005L).size());
    assertEquals(3, service.listAllActive(100L).size());

    // Replace idempotently with 2 departments
    List<MembershipDepartmentView> updated = service.replaceDepartments(100L, 5001L, List.of(
        new DeptAssignment(6002L, true, "主管"),
        new DeptAssignment(6003L, false, "协审")));
    assertEquals(2, updated.size());
    assertEquals(6002L, updated.get(0).orgId());
    assertEquals(0, service.listMembersByOrg(100L, 6005L).size());
  }
}
