package com.company.alop.iam.domain.policy;

import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.role.PlatformRole;
import com.company.alop.iam.domain.supportsession.SupportSession;
import com.company.alop.iam.domain.user.PlatformUser;
import java.time.Instant;
import java.util.Collection;
import java.util.Objects;

/**
 * Enforces platform authorization invariants per IAM-ORGANIZATION DOMAIN-SPEC:
 * <ul>
 *   <li>platform user must be ACTIVE</li>
 *   <li>platform role and permission must be ACTIVE/present</li>
 *   <li>platform authorization never requires {@code tenant_user_membership}</li>
 *   <li>platform support access to tenant data requires an active, unexpired {@link SupportSession}</li>
 * </ul>
 */
public final class PlatformAuthorizationPolicy {

  private PlatformAuthorizationPolicy() {
  }

  public static void requirePermission(
      PlatformUser user, Collection<PlatformRole> roles, String requiredPermission) {
    Objects.requireNonNull(user, "user must not be null");
    if (!user.isActive()) {
      throw new IamDomainException(
          IamErrorCodes.PLATFORM_USER_NOT_ACTIVE, 403, "Platform user is not ACTIVE");
    }
    if (requiredPermission == null || requiredPermission.isBlank()) {
      throw new IamDomainException(
          IamErrorCodes.PLATFORM_PERMISSION_DENIED, 403, "Permission code is required");
    }
    boolean granted = roles != null && roles.stream().anyMatch(r -> r.grants(requiredPermission));
    if (!granted) {
      throw new IamDomainException(
          IamErrorCodes.PLATFORM_PERMISSION_DENIED,
          403,
          "Platform permission denied: " + requiredPermission);
    }
  }

  public static void requireTenantSupportAccess(
      PlatformUser user,
      Collection<PlatformRole> roles,
      String requiredPermission,
      SupportSession supportSession,
      TenantId targetTenantId,
      String requiredScope,
      Instant now) {
    requirePermission(user, roles, requiredPermission);
    if (supportSession == null) {
      throw new IamDomainException(
          IamErrorCodes.SUPPORT_SESSION_REQUIRED,
          403,
          "Active audited SupportSession is required to access tenant business data");
    }
    supportSession.requireUsableFor(targetTenantId, requiredScope, now);
  }
}
