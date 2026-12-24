package com.company.alop.iam.domain.policy;

import com.company.alop.iam.api.enums.DataScopeType;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.model.UserId;
import com.company.alop.iam.domain.permission.DataScopeGrant;
import com.company.alop.iam.domain.role.Role;
import java.util.Collection;
import java.util.Objects;
import java.util.Set;

/** Computes the effective row-level {@link DataScopeGrant} from active tenant roles. */
public final class DataScopePolicy {

  private DataScopePolicy() {
  }

  public static DataScopeGrant resolveEffectiveScope(
      TenantId tenantId,
      UserId userId,
      Collection<Role> roles,
      Set<Long> allowedOrgIds,
      Set<Long> allowedTeamIds) {
    Objects.requireNonNull(tenantId, "tenantId must not be null");
    Objects.requireNonNull(userId, "userId must not be null");
    DataScopeType effective = DataScopeType.SELF_ONLY;
    if (roles != null) {
      for (Role role : roles) {
        if (role != null && role.belongsTo(tenantId) && role.status().isActive()) {
          effective = effective.mergeBroader(role.dataScopeType());
        }
      }
    }
    return new DataScopeGrant(tenantId, userId, effective, allowedOrgIds, allowedTeamIds);
  }
}
