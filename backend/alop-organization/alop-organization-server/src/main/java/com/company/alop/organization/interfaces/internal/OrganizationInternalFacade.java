package com.company.alop.organization.interfaces.internal;

import com.company.alop.organization.api.dto.DataScopeResolutionDto;
import com.company.alop.organization.api.dto.OrganizationTreeNodeDto;
import com.company.alop.organization.application.query.GetDataScopeTargetsQuery;
import com.company.alop.organization.application.query.ListOrganizationTreeQuery;
import com.company.alop.organization.application.query.OrganizationQueryHandler;
import com.company.alop.organization.domain.policy.DataScopeType;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Typed internal interface facade exposing organization tree and DataScope resolution queries
 * for internal RPC / mTLS adapters.
 */
public class OrganizationInternalFacade {

  private final OrganizationQueryHandler queryHandler;

  public OrganizationInternalFacade(OrganizationQueryHandler queryHandler) {
    this.queryHandler = Objects.requireNonNull(queryHandler, "queryHandler must not be null");
  }

  public List<OrganizationTreeNodeDto> listOrganizationTree(long tenantId) {
    return queryHandler.handle(new ListOrganizationTreeQuery(tenantId));
  }

  public DataScopeResolutionDto resolveDataScope(
      long tenantId, long membershipId, Long orgId, DataScopeType scopeType, Instant asOf) {
    return queryHandler.handle(new GetDataScopeTargetsQuery(tenantId, membershipId, orgId, scopeType, asOf));
  }
}
