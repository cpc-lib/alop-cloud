package cc.ivera.alop.organization.application.service;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.organization.infrastructure.persistence.entity.MembershipDepartmentRowEntity;
import cc.ivera.alop.organization.infrastructure.persistence.mapper.MembershipDepartmentMapper;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Manages many-to-many relations between tenant memberships and organization units (departments).
 * Supports 1 primary department + multiple secondary/concurrent departments.
 *
 * <p>Lock-free concurrency guarantee (P0-15): serializes concurrent {@code replaceDepartments}
 * calls per {@code (tenant_id, membership_id)} via optimistic CAS on {@code membership_dept_guard}
 * FIRST inside the local transaction so empty-gap DELETE deadlocks (MySQL 1213) and dual-primary
 * writes cannot occur.
 */
public class MembershipDepartmentService {

  private static final int MAX_CAS_RETRIES = 16;

  public record DeptAssignment(long orgId, boolean isPrimary, String title) {}

  public record MembershipDepartmentView(
      long id,
      long membershipId,
      long orgId,
      boolean isPrimary,
      String title,
      String status) {}

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public MembershipDepartmentService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public List<MembershipDepartmentView> listAllActive(long tenantId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(MembershipDepartmentMapper.class)
          .listActiveByTenant(tenantId).stream().map(MembershipDepartmentService::toView).toList();
    }
  }

  public List<MembershipDepartmentView> listByMembership(long tenantId, long membershipId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(MembershipDepartmentMapper.class)
          .listActiveByMembership(tenantId, membershipId).stream().map(MembershipDepartmentService::toView).toList();
    }
  }

  public List<MembershipDepartmentView> listMembersByOrg(long tenantId, long orgId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(MembershipDepartmentMapper.class)
          .listActiveByOrg(tenantId, orgId).stream().map(MembershipDepartmentService::toView).toList();
    }
  }

  /**
   * Atomically replaces all department assignments for a membership within a tenant.
   * Deduplicates orgIds, orders writes deterministically by orgId asc, and enforces at most
   * one primary department both in code and via {@code uk_mem_primary_dept}.
   */
  public List<MembershipDepartmentView> replaceDepartments(
      long tenantId, long membershipId, List<DeptAssignment> assignments) {
    List<DeptAssignment> normalized = normalizeAssignments(assignments);
    for (int attempt = 0; attempt < MAX_CAS_RETRIES; attempt++) {
      LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
      Long expectedGuardVersion = readOrInitGuardVersion(tenantId, membershipId, now);
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        boolean committed = false;
        try {
          MembershipDepartmentMapper mapper = session.getMapper(MembershipDepartmentMapper.class);
          if (expectedGuardVersion != null) {
            // Bump point-key guard row FIRST so MySQL acquires the row X-lock before ReadView & DELETE.
            int bumped = mapper.bumpGuardVersionCas(tenantId, membershipId, expectedGuardVersion, now);
            if (bumped != 1) {
              session.rollback();
              sleepBackoff(attempt);
              continue;
            }
          }
          mapper.deleteByMembership(tenantId, membershipId);
          for (DeptAssignment a : normalized) {
            MembershipDepartmentRowEntity row = new MembershipDepartmentRowEntity();
            row.setId(idGenerator.getAsLong());
            row.setTenantId(tenantId);
            row.setMembershipId(membershipId);
            row.setOrgId(a.orgId());
            row.setIsPrimary(a.isPrimary());
            row.setTitle(a.title());
            row.setStatus("ACTIVE");
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            mapper.insert(row);
          }
          session.commit();
          committed = true;
          return listByMembership(tenantId, membershipId);
        } catch (RuntimeException ex) {
          if (!committed) {
            session.rollback();
          }
          if (isRetryableConcurrencyError(ex) && attempt + 1 < MAX_CAS_RETRIES) {
            sleepBackoff(attempt);
            continue;
          }
          if (isRetryableConcurrencyError(ex)) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          throw ex;
        }
      }
    }
    throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
  }

  private Long readOrInitGuardVersion(long tenantId, long membershipId, LocalDateTime now) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      MembershipDepartmentMapper mapper = session.getMapper(MembershipDepartmentMapper.class);
      Long v = mapper.findGuardVersion(tenantId, membershipId);
      if (v != null) {
        return v;
      }
      mapper.insertGuardIgnore(tenantId, membershipId, now);
      return mapper.findGuardVersion(tenantId, membershipId);
    } catch (RuntimeException ex) {
      if (isMissingTable(ex)) {
        return null;
      }
      throw ex;
    }
  }

  private static List<DeptAssignment> normalizeAssignments(List<DeptAssignment> assignments) {
    if (assignments == null || assignments.isEmpty()) {
      return List.of();
    }
    Map<Long, DeptAssignment> unique = new LinkedHashMap<>();
    boolean primaryAssigned = false;
    for (DeptAssignment a : assignments) {
      if (a == null || unique.containsKey(a.orgId())) {
        continue;
      }
      boolean primary = false;
      if (a.isPrimary() && !primaryAssigned) {
        primary = true;
        primaryAssigned = true;
      }
      String title = (a.title() == null || a.title().isBlank()) ? null : a.title().trim();
      unique.put(a.orgId(), new DeptAssignment(a.orgId(), primary, title));
    }
    return unique.values().stream()
        .sorted(Comparator.comparingLong(DeptAssignment::orgId))
        .toList();
  }

  private static void sleepBackoff(int attempt) {
    try {
      long delayMs = Math.min(25L, 2L + attempt * 2L) + ThreadLocalRandom.current().nextLong(0, 4);
      Thread.sleep(delayMs);
    } catch (InterruptedException ie) {
      Thread.currentThread().interrupt();
    }
  }

  private static boolean isMissingTable(Throwable ex) {
    Throwable cur = ex;
    while (cur != null) {
      if (cur instanceof SQLException sqlEx) {
        String state = sqlEx.getSQLState();
        int code = sqlEx.getErrorCode();
        if ("42S02".equals(state) || code == 1146 || code == 42102) {
          return true;
        }
      }
      String msg = cur.getMessage();
      if (msg != null && (msg.contains("doesn't exist") || msg.contains("not found")
          || msg.contains("MEMBERSHIP_DEPT_GUARD"))) {
        return true;
      }
      cur = cur.getCause();
    }
    return false;
  }

  private static boolean isRetryableConcurrencyError(Throwable ex) {
    Throwable cur = ex;
    while (cur != null) {
      if (cur instanceof SQLException sqlEx) {
        String state = sqlEx.getSQLState();
        int code = sqlEx.getErrorCode();
        if ("40001".equals(state) || "23000".equals(state) || "23505".equals(state)
            || code == 1213 || code == 1205 || code == 1062 || code == 23505) {
          return true;
        }
      }
      String msg = cur.getMessage();
      if (msg != null && (msg.contains("Deadlock") || msg.contains("Duplicate entry")
          || msg.contains("Unique index") || msg.contains("UNIQUE constraint")
          || msg.contains("Concurrent update") || msg.contains("Timeout trying to lock"))) {
        return true;
      }
      cur = cur.getCause();
    }
    return false;
  }

  private static MembershipDepartmentView toView(MembershipDepartmentRowEntity r) {
    return new MembershipDepartmentView(
        r.getId(),
        r.getMembershipId(),
        r.getOrgId(),
        Boolean.TRUE.equals(r.getIsPrimary()),
        r.getTitle(),
        r.getStatus());
  }
}
