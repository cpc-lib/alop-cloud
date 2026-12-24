package com.company.alop.iam.application.query;

/** Query for resolving the current member's effective permissions within a tenant. */
public record GetCurrentPermissionsQuery(long tenantId, long membershipId) {
  public GetCurrentPermissionsQuery {
    if (tenantId <= 0 || membershipId <= 0) {
      throw new IllegalArgumentException("tenantId and membershipId must be positive");
    }
  }
}
