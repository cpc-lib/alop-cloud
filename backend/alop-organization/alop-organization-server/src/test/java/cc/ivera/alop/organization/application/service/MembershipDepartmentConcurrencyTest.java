package cc.ivera.alop.organization.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

/**
 * Concurrency regression test for P0-15: 12 concurrent replaceDepartments calls on the same
 * membership must complete with zero deadlocks and leave strictly 1 primary department.
 */
class MembershipDepartmentConcurrencyTest {

  @Test
  void concurrentReplaceDepartmentsZeroDeadlocksAndStrictlySinglePrimary() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:mem_dept_conc_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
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
      s.execute("""
          CREATE TABLE membership_dept_guard (
            tenant_id BIGINT NOT NULL,
            membership_id BIGINT NOT NULL,
            version BIGINT NOT NULL DEFAULT 0,
            updated_at TIMESTAMP NOT NULL,
            PRIMARY KEY (tenant_id, membership_id)
          )
          """);
    }
    SqlSessionFactory ssf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(MembershipDepartmentMapper.class), List.of("mapper/MembershipDepartmentMapper.xml"));
    MembershipDepartmentService service = new MembershipDepartmentService(
        ssf, new AtomicLong(10_000L)::incrementAndGet,
        Clock.fixed(Instant.parse("2026-12-30T00:00:00Z"), ZoneOffset.UTC));

    int threads = 12;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    AtomicInteger successes = new AtomicInteger();
    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      final long primaryOrg = 6001L + (i % 4);
      final long secondaryOrg = 6010L + (i % 3);
      futures.add(pool.submit(() -> {
        try {
          start.await();
          service.replaceDepartments(100L, 5001L, List.of(
              new DeptAssignment(primaryOrg, true, "Lead"),
              new DeptAssignment(secondaryOrg, false, "Support")));
          successes.incrementAndGet();
        } catch (Exception ex) {
          throw new RuntimeException(ex);
        }
      }));
    }
    start.countDown();
    for (Future<?> f : futures) {
      f.get();
    }
    pool.shutdown();

    assertEquals(threads, successes.get(), "All 12 concurrent replaces should succeed without deadlock");
    List<MembershipDepartmentView> finalDepts = service.listByMembership(100L, 5001L);
    assertEquals(2, finalDepts.size(), "Final state must match one clean replacement, never a merged union");
    long primaryCount = finalDepts.stream().filter(MembershipDepartmentView::isPrimary).count();
    assertEquals(1L, primaryCount, "Strictly 1 primary department must remain");
    assertTrue(finalDepts.stream().anyMatch(d -> d.orgId() >= 6001L && d.orgId() <= 6004L && d.isPrimary()));
  }
}
