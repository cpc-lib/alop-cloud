package com.company.alop.iam.domain.permission;

import com.company.alop.iam.api.enums.DataScopeType;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.model.UserId;
import java.util.Objects;
import java.util.Set;

/** Effective row-level data scope granted to a tenant membership. */
public record DataScopeGrant(
    TenantId tenantId,
    UserId userId,
    DataScopeType scopeType,
    Set<Long> allowedOrgIds,
    Set<Long> allowedTeamIds) {

  public DataScopeGrant {
    Objects.requireNonNull(tenantId, "tenantId must not be null");
    Objects.requireNonNull(userId, "userId must not be null");
    Objects.requireNonNull(scopeType, "scopeType must not be null");
    allowedOrgIds = allowedOrgIds == null ? Set.of() : Set.copyOf(allowedOrgIds);
    allowedTeamIds = allowedTeamIds == null ? Set.of() : Set.copyOf(allowedTeamIds);
  }

  public boolean canAccessRecord(TenantId recordTenantId, Long ownerUserId, Long orgId, Long teamId) {
    if (!tenantId.equals(recordTenantId)) {
      return false;
    }
    return switch (scopeType) {
      case ALL -> true;
      case ORG_AND_CHILD, ORG_ONLY -> orgId != null && allowedOrgIds.contains(orgId);
      case TEAM_ONLY -> teamId != null && allowedTeamIds.contains(teamId);
      case SELF_ONLY -> ownerUserId != null && userId.value() == ownerUserId;
    };
  }
}
