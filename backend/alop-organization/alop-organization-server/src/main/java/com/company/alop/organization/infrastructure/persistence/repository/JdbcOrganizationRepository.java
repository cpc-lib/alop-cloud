package com.company.alop.organization.infrastructure.persistence.repository;

import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.organization.infrastructure.persistence.mapper.OrganizationMapper;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, tenant-scoped MyBatis-Plus + XML repository for organization_unit, management_team,
 * management_team_member, team_resource_relation, resource_acl, and ownership_history.
 */
public class JdbcOrganizationRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public JdbcOrganizationRepository(DataSource dataSource) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(OrganizationMapper.class),
        List.of("mapper/OrganizationMapper.xml")));
  }

  public JdbcOrganizationRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  public record OrgUnit(
      long id, long tenantId, Long parentId, String orgCode, String orgName,
      String orgType, String path, int levelNo, String status) {
  }

  public void insertOrgUnit(OrgUnit unit) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OrganizationMapper.class).insertOrgUnit(
          unit.id(), unit.tenantId(), unit.parentId(), unit.orgCode(), unit.orgName(),
          unit.orgType(), unit.path(), unit.levelNo(), unit.status());
    }
  }

  public Optional<OrgUnit> findOrgUnit(long tenantId, long orgId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(OrganizationMapper.class).findOrgUnit(tenantId, orgId);
      return row == null ? Optional.empty() : Optional.of(mapOrg(row));
    }
  }

  public List<OrgUnit> listOrgUnits(long tenantId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OrganizationMapper.class).listOrgUnits(tenantId).stream()
          .map(JdbcOrganizationRepository::mapOrg)
          .toList();
    }
  }

  public void insertManagementTeam(long id, long tenantId, String teamCode, String teamName) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OrganizationMapper.class).insertManagementTeam(id, tenantId, teamCode, teamName);
    }
  }

  public void insertTeamMember(
      long id, long tenantId, long teamId, long membershipId, String roleCode,
      Instant effectiveFrom, Instant effectiveTo) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OrganizationMapper.class).insertTeamMember(
          id, tenantId, teamId, membershipId, roleCode, toUtc(effectiveFrom), toUtc(effectiveTo));
    }
  }

  public void insertTeamResourceRelation(
      long id, long tenantId, long teamId, String resourceType, long resourceId,
      String relationType, Instant effectiveFrom, Instant effectiveTo) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OrganizationMapper.class).insertTeamResourceRelation(
          id, tenantId, teamId, resourceType, resourceId, relationType, toUtc(effectiveFrom), toUtc(effectiveTo));
    }
  }

  public void insertResourceAcl(
      long id, long tenantId, String principalType, long principalId,
      String resourceType, long resourceId, String permissionCode,
      Instant effectiveFrom, Instant effectiveTo) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OrganizationMapper.class).insertResourceAcl(
          id, tenantId, principalType, principalId, resourceType, resourceId,
          permissionCode, toUtc(effectiveFrom), toUtc(effectiveTo));
    }
  }

  public void insertOwnershipHistory(
      long id, long tenantId, String businessType, long businessId,
      Long oldOwnerId, Long newOwnerId, String reason, long changedBy, Instant changedAt) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OrganizationMapper.class).insertOwnershipHistory(
          id, tenantId, businessType, businessId, oldOwnerId, newOwnerId, reason, changedBy, toUtc(changedAt));
    }
  }

  public List<Long> findSubtreeOrgIds(long tenantId, long orgId) throws SQLException {
    Optional<OrgUnit> root = findOrgUnit(tenantId, orgId);
    if (root.isEmpty()) {
      return List.of();
    }
    String cleanPrefix = root.get().path().endsWith("/") ? root.get().path() : root.get().path() + "/";
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return List.copyOf(session.getMapper(OrganizationMapper.class)
          .findSubtreeOrgIds(tenantId, orgId, cleanPrefix + "%"));
    }
  }

  public List<Long> findActiveTeamIdsForMembership(long tenantId, long membershipId, Instant now) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return List.copyOf(session.getMapper(OrganizationMapper.class)
          .findActiveTeamIdsForMembership(tenantId, membershipId, toUtc(now)));
    }
  }

  public boolean hasTeamResourceAccess(
      long tenantId, long membershipId, String resourceType, long resourceId, Instant now) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OrganizationMapper.class)
          .hasTeamResourceAccess(tenantId, membershipId, resourceType, resourceId, toUtc(now)) != null;
    }
  }

  public boolean hasResourceAclGrant(
      long tenantId, long membershipId, String resourceType, long resourceId,
      String permissionCode, Instant now) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OrganizationMapper.class)
          .hasResourceAclGrant(tenantId, membershipId, resourceType, resourceId, permissionCode, toUtc(now)) != null;
    }
  }

  private static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Object col(Map<String, Object> row, String key) {
    if (row.containsKey(key)) {
      return row.get(key);
    }
    return row.get(key.toUpperCase(Locale.ROOT));
  }

  private static OrgUnit mapOrg(Map<String, Object> row) {
    Object parent = col(row, "parent_id");
    return new OrgUnit(
        ((Number) col(row, "id")).longValue(),
        ((Number) col(row, "tenant_id")).longValue(),
        parent == null ? null : ((Number) parent).longValue(),
        (String) col(row, "org_code"),
        (String) col(row, "org_name"),
        (String) col(row, "org_type"),
        (String) col(row, "path"),
        ((Number) col(row, "level_no")).intValue(),
        (String) col(row, "status"));
  }
}
