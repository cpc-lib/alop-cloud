package com.company.alop.iam.domain.policy;

import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;
import com.company.alop.iam.domain.model.TenantId;
import java.util.Objects;

/** Enforces strict tenant isolation and forbids {@code tenant_id = 0} as an identity substitute. */
public final class TenantIsolationPolicy {

  private TenantIsolationPolicy() {
  }

  public static void requireSameTenant(TenantId actorTenantId, TenantId targetTenantId) {
    Objects.requireNonNull(actorTenantId, "actorTenantId must not be null");
    Objects.requireNonNull(targetTenantId, "targetTenantId must not be null");
    if (!actorTenantId.equals(targetTenantId)) {
      throw new IamDomainException(
          IamErrorCodes.CROSS_TENANT_ACCESS_DENIED,
          403,
          "Cross-tenant access is strictly forbidden");
    }
  }

  public static TenantId requirePositiveTenantId(long rawTenantId) {
    if (rawTenantId == 0) {
      throw new IamDomainException(
          IamErrorCodes.PLATFORM_TENANT_ZERO_FORBIDDEN,
          400,
          "tenant_id=0 is forbidden as an identity substitute");
    }
    return TenantId.of(rawTenantId);
  }
}
