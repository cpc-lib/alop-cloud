package com.company.alop.organization.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.organization.domain.policy.DataScopeType;
import com.company.alop.organization.infrastructure.persistence.repository.JdbcOrganizationRepository;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;

/**
 * Application service for Organization tree, ManagementTeam, ResourceACL, and DataScope row-level evaluation.
 */
public class OrganizationDataScopeService {

  private final JdbcOrganizationRepository repository;
  private final LongSupplier idGenerator;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(30);

  public OrganizationDataScopeService(JdbcOrganizationRepository repository) {
    this(repository, DEFAULT_IDS::nextId);
  }

  public OrganizationDataScopeService(JdbcOrganizationRepository repository, LongSupplier idGenerator) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  public JdbcOrganizationRepository.OrgUnit createOrganizationUnit(
      long tenantId, Long parentId, String orgCode, String orgName, String orgType) throws SQLException {
    if (tenantId <= 0 || orgCode == null || orgCode.isBlank() || orgName == null || orgName.isBlank()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    long id = idGenerator.getAsLong();
    String path;
    int levelNo;
    if (parentId == null) {
      path = "/" + id;
      levelNo = 1;
    } else {
      JdbcOrganizationRepository.OrgUnit parent = repository.findOrgUnit(tenantId, parentId)
          .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
      path = parent.path() + "/" + id;
      levelNo = parent.levelNo() + 1;
    }
    JdbcOrganizationRepository.OrgUnit unit = new JdbcOrganizationRepository.OrgUnit(
        id, tenantId, parentId, orgCode.trim(), orgName.trim(),
        orgType != null && !orgType.isBlank() ? orgType.trim() : "DEPARTMENT",
        path, levelNo, "ACTIVE");
    repository.insertOrgUnit(unit);
    return unit;
  }

  public List<JdbcOrganizationRepository.OrgUnit> listOrganizationTree(long tenantId) throws SQLException {
    return repository.listOrgUnits(tenantId);
  }

  public long createManagementTeam(long tenantId, String teamCode, String teamName) throws SQLException {
    long id = idGenerator.getAsLong();
    repository.insertManagementTeam(id, tenantId, teamCode.trim(), teamName.trim());
    return id;
  }

  public long addTeamMember(
      long tenantId, long teamId, long membershipId, String roleCode,
      Instant effectiveFrom, Instant effectiveTo) throws SQLException {
    long id = idGenerator.getAsLong();
    repository.insertTeamMember(id, tenantId, teamId, membershipId, roleCode, effectiveFrom, effectiveTo);
    return id;
  }

  public long assignTeamResource(
      long tenantId, long teamId, String resourceType, long resourceId,
      String relationType, Instant effectiveFrom, Instant effectiveTo) throws SQLException {
    long id = idGenerator.getAsLong();
    repository.insertTeamResourceRelation(
        id, tenantId, teamId, resourceType, resourceId, relationType, effectiveFrom, effectiveTo);
    return id;
  }

  public long grantResourceAcl(
      long tenantId, String principalType, long principalId,
      String resourceType, long resourceId, String permissionCode,
      Instant effectiveFrom, Instant effectiveTo) throws SQLException {
    long id = idGenerator.getAsLong();
    repository.insertResourceAcl(
        id, tenantId, principalType, principalId, resourceType, resourceId, permissionCode, effectiveFrom, effectiveTo);
    return id;
  }

  public long recordOwnershipChange(
      long tenantId, String businessType, long businessId,
      Long oldOwnerId, Long newOwnerId, String reason, long changedBy, Instant changedAt) throws SQLException {
    long id = idGenerator.getAsLong();
    repository.insertOwnershipHistory(
        id, tenantId, businessType, businessId, oldOwnerId, newOwnerId, reason, changedBy, changedAt);
    return id;
  }

  public record ResolvedScope(List<Long> allowedOrgIds, List<Long> allowedTeamIds) {
  }

  /**
   * Resolves concrete org/team IDs for microservice-local {@code DataScopeSqlBuilder.buildScopedPredicate}.
   */
  public ResolvedScope resolveScopeTargets(
      long tenantId, long membershipId, Long orgId, DataScopeType scopeType, Instant now) throws SQLException {
    if (tenantId <= 0 || scopeType == null) {
      return new ResolvedScope(List.of(), List.of());
    }
    return switch (scopeType) {
      case ALL, SELF -> new ResolvedScope(List.of(), List.of());
      case ORG_ONLY -> orgId == null || orgId <= 0
          ? new ResolvedScope(List.of(), List.of())
          : new ResolvedScope(
              repository.findOrgUnit(tenantId, orgId).filter(o -> "ACTIVE".equals(o.status())).isPresent()
                  ? List.of(orgId) : List.of(),
              List.of());
      case ORG_AND_SUB -> orgId == null || orgId <= 0
          ? new ResolvedScope(List.of(), List.of())
          : new ResolvedScope(repository.findSubtreeOrgIds(tenantId, orgId), List.of());
      case TEAM -> membershipId <= 0
          ? new ResolvedScope(List.of(), List.of())
          : new ResolvedScope(List.of(), repository.findActiveTeamIdsForMembership(tenantId, membershipId, now));
    };
  }

  /**
   * Evaluates row-level access combining DataScope policy, Organization subtree path,
   * ManagementTeam resource responsibility, and explicit ResourceACL grants.
   */
  public boolean canAccessResource(
      long tenantId,
      long membershipId,
      Long userOrgId,
      DataScopeType dataScope,
      String resourceType,
      long resourceId,
      Long resourceOrgId,
      String permissionCode,
      Instant now) throws SQLException {
    if (tenantId <= 0 || membershipId <= 0 || dataScope == null) {
      return false;
    }
    if (dataScope == DataScopeType.ALL) {
      return true;
    }
    if (dataScope == DataScopeType.ORG_ONLY && userOrgId != null && userOrgId.equals(resourceOrgId)) {
      return true;
    }
    if (dataScope == DataScopeType.ORG_AND_SUB && userOrgId != null && resourceOrgId != null) {
      if (userOrgId.equals(resourceOrgId)) {
        return true;
      }
      Optional<JdbcOrganizationRepository.OrgUnit> userOrg = repository.findOrgUnit(tenantId, userOrgId);
      Optional<JdbcOrganizationRepository.OrgUnit> resOrg = repository.findOrgUnit(tenantId, resourceOrgId);
      if (userOrg.isPresent() && resOrg.isPresent()) {
        String prefix = userOrg.get().path() + "/";
        if (resOrg.get().path().startsWith(prefix)) {
          return true;
        }
      }
    }
    if (dataScope == DataScopeType.TEAM
        && repository.hasTeamResourceAccess(tenantId, membershipId, resourceType, resourceId, now)) {
      return true;
    }
    return permissionCode != null
        && repository.hasResourceAclGrant(tenantId, membershipId, resourceType, resourceId, permissionCode, now);
  }
}
