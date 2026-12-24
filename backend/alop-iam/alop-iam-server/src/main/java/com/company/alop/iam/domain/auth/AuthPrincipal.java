package com.company.alop.iam.domain.auth;

import com.company.alop.iam.domain.model.MembershipId;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.model.UserId;
import com.company.alop.iam.domain.permission.DataScopeGrant;
import java.util.Objects;
import java.util.Set;

/** Verified immutable principal derived strictly from server-verified JWT and IAM state. */
public record AuthPrincipal(
    UserId userId,
    TenantId tenantId,
    MembershipId membershipId,
    Set<String> roleCodes,
    Set<String> permissionCodes,
    DataScopeGrant dataScope) {

  public AuthPrincipal {
    Objects.requireNonNull(userId, "userId must not be null");
    Objects.requireNonNull(tenantId, "tenantId must not be null");
    Objects.requireNonNull(membershipId, "membershipId must not be null");
    roleCodes = roleCodes == null ? Set.of() : Set.copyOf(roleCodes);
    permissionCodes = permissionCodes == null ? Set.of() : Set.copyOf(permissionCodes);
  }

  public boolean hasPermission(String permissionCode) {
    return permissionCode != null && permissionCodes.contains(permissionCode);
  }
}
