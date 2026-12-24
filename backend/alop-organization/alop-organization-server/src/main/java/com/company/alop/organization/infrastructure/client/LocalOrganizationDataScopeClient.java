package com.company.alop.organization.infrastructure.client;

import com.company.alop.organization.api.client.OrganizationDataScopeClient;
import com.company.alop.organization.api.dto.DataScopeResolutionDto;
import com.company.alop.organization.api.dto.OrganizationTreeNodeDto;
import com.company.alop.organization.application.assembler.OrganizationDtoAssembler;
import com.company.alop.organization.application.service.OrganizationDataScopeService;
import com.company.alop.organization.domain.policy.DataScopeType;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * In-process {@link OrganizationDataScopeClient} adapter backed by {@link OrganizationDataScopeService}.
 */
public class LocalOrganizationDataScopeClient implements OrganizationDataScopeClient {

  private final OrganizationDataScopeService service;

  public LocalOrganizationDataScopeClient(OrganizationDataScopeService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  @Override
  public DataScopeResolutionDto resolveScopeTargets(
      long tenantId, long membershipId, Long orgId, String scopeType, Instant now) {
    if (scopeType == null || scopeType.isBlank()) {
      return new DataScopeResolutionDto(List.of(), List.of());
    }
    try {
      DataScopeType parsed = DataScopeType.valueOf(scopeType.trim().toUpperCase());
      return OrganizationDtoAssembler.toDto(
          service.resolveScopeTargets(tenantId, membershipId, orgId, parsed, now));
    } catch (IllegalArgumentException ex) {
      return new DataScopeResolutionDto(List.of(), List.of());
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to resolve DataScope targets", ex);
    }
  }

  @Override
  public List<OrganizationTreeNodeDto> listOrganizationTree(long tenantId) {
    try {
      return OrganizationDtoAssembler.toTreeFromRecords(tenantId, service.listOrganizationTree(tenantId));
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to list organization tree", ex);
    }
  }

  @Override
  public boolean hasResourceAccess(
      long tenantId,
      long membershipId,
      Long userOrgId,
      String dataScope,
      String resourceType,
      long resourceId,
      Long resourceOrgId,
      String permissionCode,
      Instant now) {
    if (dataScope == null || dataScope.isBlank()) {
      return false;
    }
    try {
      DataScopeType parsed = DataScopeType.valueOf(dataScope.trim().toUpperCase());
      return service.canAccessResource(
          tenantId, membershipId, userOrgId, parsed, resourceType, resourceId, resourceOrgId, permissionCode, now);
    } catch (IllegalArgumentException ex) {
      return false;
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to evaluate resource access", ex);
    }
  }
}
