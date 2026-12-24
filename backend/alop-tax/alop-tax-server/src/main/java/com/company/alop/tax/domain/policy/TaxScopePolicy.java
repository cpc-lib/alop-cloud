package com.company.alop.tax.domain.policy;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tax.domain.model.TaxErrors;

/**
 * Enforces platform ({@code tenantId = 0}) vs tenant-scoped visibility and mutation rules (INV-TAX-6).
 */
public final class TaxScopePolicy {

  public static final long PLATFORM_TENANT_ID = 0L;

  private TaxScopePolicy() {
  }

  public static boolean isPlatformScope(long tenantId) {
    return tenantId == PLATFORM_TENANT_ID;
  }

  public static boolean canView(long actorTenantId, boolean isPlatformAdmin, long resourceTenantId) {
    if (isPlatformAdmin) {
      return true;
    }
    return resourceTenantId == PLATFORM_TENANT_ID || resourceTenantId == actorTenantId;
  }

  public static boolean canManage(long actorTenantId, boolean isPlatformAdmin, long resourceTenantId) {
    if (isPlatformScope(resourceTenantId)) {
      return isPlatformAdmin;
    }
    return actorTenantId == resourceTenantId;
  }

  public static void requireViewAccess(long actorTenantId, boolean isPlatformAdmin, long resourceTenantId) {
    if (!canView(actorTenantId, isPlatformAdmin, resourceTenantId)) {
      throw new BusinessException(TaxErrors.RULE_FORBIDDEN);
    }
  }

  public static void requireManageAccess(long actorTenantId, boolean isPlatformAdmin, long resourceTenantId) {
    if (!canManage(actorTenantId, isPlatformAdmin, resourceTenantId)) {
      throw new BusinessException(TaxErrors.RULE_FORBIDDEN);
    }
  }
}
