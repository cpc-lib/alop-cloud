package com.company.alop.asset.domain.policy;

import com.company.alop.asset.domain.conflictgroup.ResourceConflictGroup;
import com.company.alop.asset.domain.resourceunit.ResourceUnit;
import java.util.Objects;
import java.util.Set;

/**
 * Policy enforcing tenant isolation and whole-unit / child-room mutual exclusion within conflict groups.
 */
public final class ConflictGroupPolicy {

  private ConflictGroupPolicy() { }

  public static void validateMemberAddition(ResourceConflictGroup group, ResourceUnit resource) {
    Objects.requireNonNull(group, "group must not be null");
    Objects.requireNonNull(resource, "resource must not be null");
    if (group.tenantId() != resource.tenantId()) {
      throw new IllegalStateException("TENANT_MISMATCH");
    }
  }

  public static Set<Long> effectiveConflictScope(
      ResourceConflictGroup group, long tenantId, long resourceUnitId) {
    if (resourceUnitId <= 0 || tenantId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    if (group == null) {
      return Set.of(resourceUnitId);
    }
    if (group.tenantId() != tenantId) {
      throw new IllegalStateException("TENANT_MISMATCH");
    }
    return group.conflictScope(resourceUnitId);
  }
}
