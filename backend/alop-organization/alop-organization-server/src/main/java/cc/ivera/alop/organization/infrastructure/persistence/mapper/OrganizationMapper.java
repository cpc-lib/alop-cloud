package cc.ivera.alop.organization.infrastructure.persistence.mapper;

import cc.ivera.alop.organization.infrastructure.persistence.entity.OrganizationUnitRowEntity;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for organization, management teams, resource ACL, and ownership history. */
public interface OrganizationMapper {

  int insertOrgUnit(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("parentId") Long parentId,
      @Param("orgCode") String orgCode,
      @Param("orgName") String orgName,
      @Param("orgType") String orgType,
      @Param("path") String path,
      @Param("levelNo") int levelNo,
      @Param("status") String status);

  OrganizationUnitRowEntity findOrgUnit(@Param("tenantId") long tenantId, @Param("orgId") long orgId);

  List<OrganizationUnitRowEntity> listOrgUnits(@Param("tenantId") long tenantId);

  int insertManagementTeam(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("teamCode") String teamCode,
      @Param("teamName") String teamName);

  int insertTeamMember(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("teamId") long teamId,
      @Param("membershipId") long membershipId,
      @Param("roleCode") String roleCode,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo);

  int insertTeamResourceRelation(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("teamId") long teamId,
      @Param("resourceType") String resourceType,
      @Param("resourceId") long resourceId,
      @Param("relationType") String relationType,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo);

  int insertResourceAcl(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("principalType") String principalType,
      @Param("principalId") long principalId,
      @Param("resourceType") String resourceType,
      @Param("resourceId") long resourceId,
      @Param("permissionCode") String permissionCode,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo);

  int insertOwnershipHistory(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("businessType") String businessType,
      @Param("businessId") long businessId,
      @Param("oldOwnerId") Long oldOwnerId,
      @Param("newOwnerId") Long newOwnerId,
      @Param("reason") String reason,
      @Param("changedBy") long changedBy,
      @Param("changedAt") LocalDateTime changedAt);

  List<Long> findSubtreeOrgIds(
      @Param("tenantId") long tenantId,
      @Param("orgId") long orgId,
      @Param("pathPattern") String pathPattern);

  List<Long> findActiveTeamIdsForMembership(
      @Param("tenantId") long tenantId,
      @Param("membershipId") long membershipId,
      @Param("now") LocalDateTime now);

  Integer hasTeamResourceAccess(
      @Param("tenantId") long tenantId,
      @Param("membershipId") long membershipId,
      @Param("resourceType") String resourceType,
      @Param("resourceId") long resourceId,
      @Param("now") LocalDateTime now);

  Integer hasResourceAclGrant(
      @Param("tenantId") long tenantId,
      @Param("membershipId") long membershipId,
      @Param("resourceType") String resourceType,
      @Param("resourceId") long resourceId,
      @Param("permissionCode") String permissionCode,
      @Param("now") LocalDateTime now);

  Long findTreeVersion(@Param("tenantId") long tenantId);

  int insertTreeVersionIgnore(
      @Param("tenantId") long tenantId,
      @Param("updatedAt") LocalDateTime updatedAt);

  int bumpTreeVersionCas(
      @Param("tenantId") long tenantId,
      @Param("expectedVersion") long expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);
}
