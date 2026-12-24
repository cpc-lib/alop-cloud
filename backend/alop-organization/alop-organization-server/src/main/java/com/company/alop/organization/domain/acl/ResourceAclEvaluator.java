package com.company.alop.organization.domain.acl;

import java.time.Instant;
import java.util.Collection;
import java.util.Set;

/**
 * Pure domain evaluator for explicit tenant-scoped {@link ResourceAclGrant} collections.
 */
public final class ResourceAclEvaluator {

  private ResourceAclEvaluator() {
  }

  public static boolean isGranted(
      Collection<ResourceAclGrant> grants,
      long tenantId,
      long membershipId,
      Set<Long> activeTeamIds,
      String resourceType,
      long resourceId,
      String permissionCode,
      Instant now) {
    if (grants == null || grants.isEmpty() || tenantId <= 0 || membershipId <= 0 || permissionCode == null) {
      return false;
    }
    for (ResourceAclGrant grant : grants) {
      if (grant.grants(tenantId, membershipId, activeTeamIds, resourceType, resourceId, permissionCode, now)) {
        return true;
      }
    }
    return false;
  }
}
