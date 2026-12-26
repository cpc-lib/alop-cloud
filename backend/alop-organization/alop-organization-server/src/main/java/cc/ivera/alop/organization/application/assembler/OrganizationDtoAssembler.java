package cc.ivera.alop.organization.application.assembler;

import cc.ivera.alop.organization.api.dto.DataScopeResolutionDto;
import cc.ivera.alop.organization.api.dto.ManagementTeamDto;
import cc.ivera.alop.organization.api.dto.OrganizationTreeNodeDto;
import cc.ivera.alop.organization.api.dto.OrganizationUnitDto;
import cc.ivera.alop.organization.api.dto.OwnershipHistoryDto;
import cc.ivera.alop.organization.api.dto.ResourceAclDto;
import cc.ivera.alop.organization.api.enums.OrganizationStatus;
import cc.ivera.alop.organization.api.enums.OrganizationUnitType;
import cc.ivera.alop.organization.application.service.OrganizationDataScopeService;
import cc.ivera.alop.organization.domain.acl.ResourceAclGrant;
import cc.ivera.alop.organization.domain.managementteam.ManagementTeam;
import cc.ivera.alop.organization.domain.organizationunit.OrganizationTreeBuilder;
import cc.ivera.alop.organization.domain.organizationunit.OrganizationUnit;
import cc.ivera.alop.organization.domain.resourceresponsibility.OwnershipHistory;
import cc.ivera.alop.organization.infrastructure.persistence.repository.JdbcOrganizationRepository;
import java.util.List;

/**
 * Stateless assembler translating between domain models, persistence records, and API DTOs.
 */
public final class OrganizationDtoAssembler {

  private OrganizationDtoAssembler() {
  }

  public static OrganizationUnitDto toDto(OrganizationUnit unit) {
    return new OrganizationUnitDto(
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

  public static OrganizationUnitDto toDto(JdbcOrganizationRepository.OrgUnit unit) {
    return new OrganizationUnitDto(
        unit.id(),
        unit.tenantId(),
        unit.parentId(),
        unit.orgCode(),
        unit.orgName(),
        unit.orgType(),
        unit.path(),
        unit.levelNo(),
        unit.status());
  }

  public static OrganizationUnit toDomain(JdbcOrganizationRepository.OrgUnit record) {
    return new OrganizationUnit(
        record.id(),
        record.tenantId(),
        record.parentId(),
        record.orgCode(),
        record.orgName(),
        parseUnitType(record.orgType()),
        record.path(),
        record.levelNo(),
        parseStatus(record.status()));
  }

  public static List<OrganizationTreeNodeDto> toTreeFromRecords(
      long tenantId, List<JdbcOrganizationRepository.OrgUnit> records) {
    List<OrganizationUnit> units = records == null
        ? List.of()
        : records.stream().map(OrganizationDtoAssembler::toDomain).toList();
    return OrganizationTreeBuilder.buildTree(tenantId, units);
  }

  public static ManagementTeamDto toDto(ManagementTeam team) {
    return new ManagementTeamDto(
        team.id(),
        team.tenantId(),
        team.teamCode(),
        team.teamName(),
        team.status().name(),
        team.version());
  }

  public static ResourceAclDto toDto(ResourceAclGrant grant) {
    return new ResourceAclDto(
        grant.id(),
        grant.tenantId(),
        grant.principalType().name(),
        grant.principalId(),
        grant.resourceType(),
        grant.resourceId(),
        grant.permissionCode(),
        grant.effectiveWindow().effectiveFrom(),
        grant.effectiveWindow().effectiveTo());
  }

  public static OwnershipHistoryDto toDto(OwnershipHistory history) {
    return new OwnershipHistoryDto(
        history.id(),
        history.tenantId(),
        history.businessType().name(),
        history.businessId(),
        history.oldOwnerId(),
        history.newOwnerId(),
        history.reason(),
        history.changedBy(),
        history.changedAt(),
        history.effectiveWindow().effectiveFrom(),
        history.effectiveWindow().effectiveTo());
  }

  public static DataScopeResolutionDto toDto(OrganizationDataScopeService.ResolvedScope scope) {
    return new DataScopeResolutionDto(scope.allowedOrgIds(), scope.allowedTeamIds());
  }

  private static OrganizationUnitType parseUnitType(String raw) {
    if (raw == null || raw.isBlank()) {
      return OrganizationUnitType.DEPARTMENT;
    }
    try {
      return OrganizationUnitType.valueOf(raw.trim().toUpperCase());
    } catch (IllegalArgumentException ex) {
      return OrganizationUnitType.DEPARTMENT;
    }
  }

  private static OrganizationStatus parseStatus(String raw) {
    if (raw == null || raw.isBlank()) {
      return OrganizationStatus.ACTIVE;
    }
    try {
      return OrganizationStatus.valueOf(raw.trim().toUpperCase());
    } catch (IllegalArgumentException ex) {
      return OrganizationStatus.ACTIVE;
    }
  }
}
