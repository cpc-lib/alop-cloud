package cc.ivera.alop.organization.application.service;

import cc.ivera.alop.organization.infrastructure.persistence.entity.MembershipDepartmentRowEntity;
import cc.ivera.alop.organization.infrastructure.persistence.mapper.MembershipDepartmentMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Manages many-to-many relations between tenant memberships and organization units (departments).
 * Supports 1 primary department + multiple secondary/concurrent departments.
 */
public class MembershipDepartmentService {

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
   * Deduplicates orgIds and enforces at most one primary department.
   */
  public List<MembershipDepartmentView> replaceDepartments(
      long tenantId, long membershipId, List<DeptAssignment> assignments) {
    LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      MembershipDepartmentMapper mapper = session.getMapper(MembershipDepartmentMapper.class);
      mapper.deleteByMembership(tenantId, membershipId);
      if (assignments != null && !assignments.isEmpty()) {
        Set<Long> seenOrgIds = new HashSet<>();
        boolean primaryAssigned = false;
        for (DeptAssignment a : assignments) {
          if (a == null || !seenOrgIds.add(a.orgId())) {
            continue;
          }
          boolean primary = false;
          if (a.isPrimary() && !primaryAssigned) {
            primary = true;
            primaryAssigned = true;
          }
          MembershipDepartmentRowEntity row = new MembershipDepartmentRowEntity();
          row.setId(idGenerator.getAsLong());
          row.setTenantId(tenantId);
          row.setMembershipId(membershipId);
          row.setOrgId(a.orgId());
          row.setIsPrimary(primary);
          row.setTitle(a.title() == null || a.title().isBlank() ? null : a.title().trim());
          row.setStatus("ACTIVE");
          row.setCreatedAt(now);
          row.setUpdatedAt(now);
          mapper.insert(row);
        }
      }
      session.commit();
    }
    return listByMembership(tenantId, membershipId);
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
