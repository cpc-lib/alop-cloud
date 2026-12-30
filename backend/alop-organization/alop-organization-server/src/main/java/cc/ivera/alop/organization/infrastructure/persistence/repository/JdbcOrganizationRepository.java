package cc.ivera.alop.organization.infrastructure.persistence.repository;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.organization.infrastructure.persistence.entity.OrganizationUnitRowEntity;
import cc.ivera.alop.organization.infrastructure.persistence.mapper.OrganizationMapper;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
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

  /**
   * Atomically creates an organization unit under {@code organization_tree_version} optimistic CAS
   * so parent {@code path} resolution and child insert share a single serialized local transaction
   * without {@code SELECT ... FOR UPDATE}.
   */
  public OrgUnit createOrgUnitAtomically(
      long id, long tenantId, Long parentId, String orgCode, String orgName, String orgType, Instant now)
      throws SQLException {
    LocalDateTime nowUtc = toUtc(now != null ? now : Instant.now());
    for (int attempt = 0; attempt < 5; attempt++) {
      Long expectedTreeVer = readOrInitTreeVersion(tenantId, nowUtc);
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        boolean committed = false;
        try {
          OrganizationMapper mapper = session.getMapper(OrganizationMapper.class);
          if (expectedTreeVer != null
              && mapper.bumpTreeVersionCas(tenantId, expectedTreeVer, nowUtc) != 1) {
            session.rollback();
            continue;
          }
          String path;
          int levelNo;
          if (parentId == null) {
            path = "/" + id;
            levelNo = 1;
          } else {
            OrganizationUnitRowEntity parent = mapper.findOrgUnit(tenantId, parentId);
            if (parent == null) {
              throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
            }
            path = parent.getPath() + "/" + id;
            levelNo = (parent.getLevelNo() == null ? 0 : parent.getLevelNo()) + 1;
          }
          OrgUnit unit = new OrgUnit(id, tenantId, parentId, orgCode, orgName, orgType, path, levelNo, "ACTIVE");
          mapper.insertOrgUnit(
              unit.id(), unit.tenantId(), unit.parentId(), unit.orgCode(), unit.orgName(),
              unit.orgType(), unit.path(), unit.levelNo(), unit.status());
          session.commit();
          committed = true;
          return unit;
        } finally {
          if (!committed) {
            session.rollback();
          }
        }
      }
    }
    throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
  }

  private Long readOrInitTreeVersion(long tenantId, LocalDateTime nowUtc) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      OrganizationMapper mapper = session.getMapper(OrganizationMapper.class);
      Long v = mapper.findTreeVersion(tenantId);
      if (v != null) {
        return v;
      }
      mapper.insertTreeVersionIgnore(tenantId, nowUtc);
      return mapper.findTreeVersion(tenantId);
    } catch (RuntimeException ex) {
      String msg = ex.getMessage();
      Throwable cur = ex;
      while (cur != null) {
        if (cur instanceof SQLException sqlEx
            && ("42S02".equals(sqlEx.getSQLState()) || sqlEx.getErrorCode() == 1146 || sqlEx.getErrorCode() == 42102)) {
          return null;
        }
        cur = cur.getCause();
      }
      if (msg != null && (msg.contains("doesn't exist") || msg.contains("not found")
          || msg.contains("ORGANIZATION_TREE_VERSION"))) {
        return null;
      }
      throw ex;
    }
  }

  public Optional<OrgUnit> findOrgUnit(long tenantId, long orgId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      OrganizationUnitRowEntity row = session.getMapper(OrganizationMapper.class).findOrgUnit(tenantId, orgId);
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

  private static OrgUnit mapOrg(OrganizationUnitRowEntity row) {
    return new OrgUnit(
        row.getId(),
        row.getTenantId(),
        row.getParentId(),
        row.getOrgCode(),
        row.getOrgName(),
        row.getOrgType(),
        row.getPath(),
        row.getLevelNo() == null ? 0 : row.getLevelNo(),
        row.getStatus());
  }
}
