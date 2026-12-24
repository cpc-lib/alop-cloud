package com.company.alop.organization.infrastructure.persistence.converter;

import com.company.alop.organization.api.enums.OrganizationStatus;
import com.company.alop.organization.api.enums.OrganizationUnitType;
import com.company.alop.organization.api.enums.OwnershipBusinessType;
import com.company.alop.organization.api.enums.PrincipalType;
import com.company.alop.organization.api.enums.ResourceRelationType;
import com.company.alop.organization.domain.acl.ResourceAclGrant;
import com.company.alop.organization.domain.managementteam.ManagementTeam;
import com.company.alop.organization.domain.managementteam.ManagementTeamMember;
import com.company.alop.organization.domain.model.EffectiveWindow;
import com.company.alop.organization.domain.organizationunit.OrganizationUnit;
import com.company.alop.organization.domain.resourceresponsibility.OwnershipHistory;
import com.company.alop.organization.domain.resourceresponsibility.TeamResourceRelation;
import com.company.alop.organization.infrastructure.persistence.entity.ManagementTeamEntity;
import com.company.alop.organization.infrastructure.persistence.entity.ManagementTeamMemberEntity;
import com.company.alop.organization.infrastructure.persistence.entity.OrganizationUnitEntity;
import com.company.alop.organization.infrastructure.persistence.entity.OwnershipHistoryEntity;
import com.company.alop.organization.infrastructure.persistence.entity.ResourceAclEntity;
import com.company.alop.organization.infrastructure.persistence.entity.TeamResourceRelationEntity;
import com.company.alop.organization.infrastructure.persistence.repository.JdbcOrganizationRepository;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * Bidirectional converter between persistence entities/records and domain models (UTC timestamps).
 */
public final class OrganizationPersistenceConverter {

  private OrganizationPersistenceConverter() {
  }

  public static OrganizationUnitEntity toEntity(OrganizationUnit unit) {
    return new OrganizationUnitEntity(
        unit.id(),
        unit.tenantId(),
        unit.parentId(),
        unit.orgCode(),
        unit.orgName(),
        unit.orgType().name(),
        unit.path(),
        unit.levelNo(),
        unit.status().name());
  }

  public static OrganizationUnit toDomain(OrganizationUnitEntity entity) {
    return new OrganizationUnit(
        entity.id(),
        entity.tenantId(),
        entity.parentId(),
        entity.orgCode(),
        entity.orgName(),
        OrganizationUnitType.valueOf(entity.orgType().trim().toUpperCase()),
        entity.path(),
        entity.levelNo(),
        OrganizationStatus.valueOf(entity.status().trim().toUpperCase()));
  }

  public static JdbcOrganizationRepository.OrgUnit toRecord(OrganizationUnit unit) {
    return new JdbcOrganizationRepository.OrgUnit(
        unit.id(),
        unit.tenantId(),
        unit.parentId(),
        unit.orgCode(),
        unit.orgName(),
        unit.orgType().name(),
        unit.path(),
        unit.levelNo(),
        unit.status().name());
  }

  public static ManagementTeamEntity toEntity(ManagementTeam team) {
    return new ManagementTeamEntity(
        team.id(),
        team.tenantId(),
        team.teamCode(),
        team.teamName(),
        team.status().name(),
        team.version());
  }

  public static ManagementTeam toDomain(ManagementTeamEntity entity) {
    return new ManagementTeam(
        entity.id(),
        entity.tenantId(),
        entity.teamCode(),
        entity.teamName(),
        OrganizationStatus.valueOf(entity.status().trim().toUpperCase()),
        entity.version());
  }

  public static ManagementTeamMemberEntity toEntity(ManagementTeamMember member) {
    return new ManagementTeamMemberEntity(
        member.id(),
        member.tenantId(),
        member.teamId(),
        member.membershipId(),
        member.roleCode(),
        toUtc(member.effectiveWindow().effectiveFrom()),
        toUtc(member.effectiveWindow().effectiveTo()),
        member.status());
  }

  public static ManagementTeamMember toDomain(ManagementTeamMemberEntity entity) {
    return new ManagementTeamMember(
        entity.id(),
        entity.tenantId(),
        entity.teamId(),
        entity.membershipId(),
        entity.roleCode(),
        EffectiveWindow.between(fromUtc(entity.effectiveFrom()), fromUtc(entity.effectiveTo())),
        entity.status());
  }

  public static TeamResourceRelationEntity toEntity(TeamResourceRelation relation) {
    return new TeamResourceRelationEntity(
        relation.id(),
        relation.tenantId(),
        relation.teamId(),
        relation.resourceType(),
        relation.resourceId(),
        relation.relationType().name(),
        toUtc(relation.effectiveWindow().effectiveFrom()),
        toUtc(relation.effectiveWindow().effectiveTo()));
  }

  public static TeamResourceRelation toDomain(TeamResourceRelationEntity entity) {
    return new TeamResourceRelation(
        entity.id(),
        entity.tenantId(),
        entity.teamId(),
        entity.resourceType(),
        entity.resourceId(),
        ResourceRelationType.valueOf(entity.relationType().trim().toUpperCase()),
        EffectiveWindow.between(fromUtc(entity.effectiveFrom()), fromUtc(entity.effectiveTo())));
  }

  public static ResourceAclEntity toEntity(ResourceAclGrant grant) {
    return new ResourceAclEntity(
        grant.id(),
        grant.tenantId(),
        grant.principalType().name(),
        grant.principalId(),
        grant.resourceType(),
        grant.resourceId(),
        grant.permissionCode(),
        toUtc(grant.effectiveWindow().effectiveFrom()),
        toUtc(grant.effectiveWindow().effectiveTo()));
  }

  public static ResourceAclGrant toDomain(ResourceAclEntity entity) {
    return new ResourceAclGrant(
        entity.id(),
        entity.tenantId(),
        PrincipalType.valueOf(entity.principalType().trim().toUpperCase()),
        entity.principalId(),
        entity.resourceType(),
        entity.resourceId(),
        entity.permissionCode(),
        EffectiveWindow.between(fromUtc(entity.effectiveFrom()), fromUtc(entity.effectiveTo())));
  }

  public static OwnershipHistoryEntity toEntity(OwnershipHistory history) {
    return new OwnershipHistoryEntity(
        history.id(),
        history.tenantId(),
        history.businessType().name(),
        history.businessId(),
        history.oldOwnerId(),
        history.newOwnerId(),
        history.reason(),
        history.changedBy(),
        toUtc(history.changedAt()),
        toUtc(history.effectiveWindow().effectiveFrom()),
        toUtc(history.effectiveWindow().effectiveTo()));
  }

  public static OwnershipHistory toDomain(OwnershipHistoryEntity entity) {
    Instant changedAt = fromUtc(entity.changedAt());
    Instant effectiveFrom = entity.effectiveFrom() != null ? fromUtc(entity.effectiveFrom()) : changedAt;
    return new OwnershipHistory(
        entity.id(),
        entity.tenantId(),
        OwnershipBusinessType.valueOf(entity.businessType().trim().toUpperCase()),
        entity.businessId(),
        entity.oldOwnerId(),
        entity.newOwnerId(),
        entity.reason(),
        entity.changedBy(),
        changedAt,
        EffectiveWindow.between(effectiveFrom, fromUtc(entity.effectiveTo())));
  }

  public static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  public static Instant fromUtc(LocalDateTime dateTime) {
    return dateTime == null ? null : dateTime.toInstant(ZoneOffset.UTC);
  }
}
