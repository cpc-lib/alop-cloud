package com.company.alop.framework.datascope;

import java.util.Set;

/**
 * Verified per-request RBAC and row-level DataScope context.
 */
public record DataScopeContext(
    long tenantId,
    long membershipId,
    long userId,
    Long orgId,
    DataScopeType scopeType,
    String resourceType,
    Set<String> permissions) {

  public DataScopeContext {
    permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
    scopeType = scopeType == null ? DataScopeType.SELF : scopeType;
    resourceType = resourceType == null ? "" : resourceType;
  }

  public boolean hasPermission(String permissionCode) {
    return permissionCode != null && permissions.contains(permissionCode);
  }
}
