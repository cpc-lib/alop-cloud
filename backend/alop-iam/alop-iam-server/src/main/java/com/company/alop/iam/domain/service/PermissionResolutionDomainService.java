package com.company.alop.iam.domain.service;

import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.model.UserId;
import com.company.alop.iam.domain.permission.DataScopeGrant;
import com.company.alop.iam.domain.permission.Permission;
import com.company.alop.iam.domain.policy.DataScopePolicy;
import com.company.alop.iam.domain.role.Role;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Pure domain service resolving effective permissions and data scope for a tenant member. */
public final class PermissionResolutionDomainService {

  public Set<String> resolveEffectivePermissions(
      TenantId tenantId, Collection<Role> roles, Map<Long, Permission> permissionCatalog) {
    Set<String> codes = new LinkedHashSet<>();
    if (roles == null || permissionCatalog == null) {
      return codes;
    }
    for (Role role : roles) {
      if (role == null || !role.belongsTo(tenantId) || !role.status().isActive()) {
        continue;
      }
      for (Long permissionId : role.permissionIds()) {
        Permission perm = permissionCatalog.get(permissionId);
        if (perm != null && perm.active()) {
          codes.add(perm.permissionCode());
        }
      }
    }
    return Set.copyOf(codes);
  }

  public DataScopeGrant resolveDataScope(
      TenantId tenantId,
      UserId userId,
      Collection<Role> roles,
      Set<Long> allowedOrgIds,
      Set<Long> allowedTeamIds) {
    return DataScopePolicy.resolveEffectiveScope(tenantId, userId, roles, allowedOrgIds, allowedTeamIds);
  }
}
