package com.company.alop.iam.application.query;

/** Query for resolving the current member's row-level data scope within a tenant. */
public record GetDataScopeQuery(long tenantId, long userId, long membershipId) {
  public GetDataScopeQuery {
    if (tenantId <= 0 || userId <= 0 || membershipId <= 0) {
      throw new IllegalArgumentException("tenantId, userId, and membershipId must be positive");
    }
  }
}
