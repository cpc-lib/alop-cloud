package com.company.alop.organization.application.query;

import com.company.alop.organization.api.dto.DataScopeResolutionDto;
import com.company.alop.organization.api.dto.OrganizationTreeNodeDto;
import com.company.alop.organization.api.dto.OwnershipHistoryDto;
import com.company.alop.organization.application.assembler.OrganizationDtoAssembler;
import com.company.alop.organization.domain.model.OrganizationDomainException;
import com.company.alop.organization.domain.model.OrganizationErrorCode;
import com.company.alop.organization.domain.organizationunit.OrganizationTreeBuilder;
import com.company.alop.organization.domain.organizationunit.OrganizationUnit;
import com.company.alop.organization.domain.repository.ManagementTeamRepository;
import com.company.alop.organization.domain.repository.OrganizationUnitRepository;
import com.company.alop.organization.domain.repository.ResourceResponsibilityRepository;
import com.company.alop.organization.domain.resourceresponsibility.OwnershipHistory;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Read-side query handler enforcing tenant scope on all projections.
 */
public class OrganizationQueryHandler {

  private final OrganizationUnitRepository orgRepository;
  private final ManagementTeamRepository teamRepository;
  private final ResourceResponsibilityRepository responsibilityRepository;
  private final Clock clock;

  public OrganizationQueryHandler(
      OrganizationUnitRepository orgRepository,
      ManagementTeamRepository teamRepository,
      ResourceResponsibilityRepository responsibilityRepository,
      Clock clock) {
    this.orgRepository = Objects.requireNonNull(orgRepository, "orgRepository must not be null");
    this.teamRepository = Objects.requireNonNull(teamRepository, "teamRepository must not be null");
    this.responsibilityRepository = Objects.requireNonNull(
        responsibilityRepository, "responsibilityRepository must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public List<OrganizationTreeNodeDto> handle(ListOrganizationTreeQuery query) {
    Objects.requireNonNull(query, "query must not be null");
    if (query.tenantId() <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN, "tenantId must be positive");
    }
    List<OrganizationUnit> units = orgRepository.listByTenant(query.tenantId());
    return OrganizationTreeBuilder.buildTree(query.tenantId(), units);
  }

  public DataScopeResolutionDto handle(GetDataScopeTargetsQuery query) {
    Objects.requireNonNull(query, "query must not be null");
    if (query.tenantId() <= 0 || query.scopeType() == null) {
      return new DataScopeResolutionDto(List.of(), List.of());
    }
    Instant asOf = query.asOf() != null ? query.asOf() : clock.instant();
    return switch (query.scopeType()) {
      case ALL, SELF -> new DataScopeResolutionDto(List.of(), List.of());
      case ORG_ONLY -> {
        if (query.orgId() == null || query.orgId() <= 0) {
          yield new DataScopeResolutionDto(List.of(), List.of());
        }
        boolean active = orgRepository.findById(query.tenantId(), query.orgId())
            .filter(OrganizationUnit::isActive)
            .isPresent();
        yield new DataScopeResolutionDto(active ? List.of(query.orgId()) : List.of(), List.of());
      }
      case ORG_AND_SUB -> {
        if (query.orgId() == null || query.orgId() <= 0) {
          yield new DataScopeResolutionDto(List.of(), List.of());
        }
        yield new DataScopeResolutionDto(
            orgRepository.findSubtreeIds(query.tenantId(), query.orgId()), List.of());
      }
      case TEAM -> {
        if (query.membershipId() <= 0) {
          yield new DataScopeResolutionDto(List.of(), List.of());
        }
        yield new DataScopeResolutionDto(
            List.of(),
            teamRepository.findActiveTeamIdsForMembership(query.tenantId(), query.membershipId(), asOf));
      }
    };
  }

  public List<OwnershipHistoryDto> handle(GetOwnershipHistoryQuery query) {
    Objects.requireNonNull(query, "query must not be null");
    if (query.tenantId() <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN, "tenantId must be positive");
    }
    List<OwnershipHistory> records = responsibilityRepository.listOwnershipHistory(
        query.tenantId(), query.businessType(), query.businessId());
    if (query.effectiveAt() != null) {
      records = records.stream().filter(h -> h.isEffectiveAt(query.effectiveAt())).toList();
    }
    return records.stream().map(OrganizationDtoAssembler::toDto).toList();
  }
}
