package com.company.alop.tenant.domain.policy;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.tenant.domain.model.SupportSession;
import java.time.Instant;
import java.util.Objects;

/** Enforces strict Tenant A/B isolation across reads and mutations. */
public final class TenantIsolationPolicy {
    private TenantIsolationPolicy() {
    }

    public static void assertSameTenant(long actorTenantId, long targetTenantId) {
        if (actorTenantId <= 0 || targetTenantId <= 0 || actorTenantId != targetTenantId) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
    }

    public static boolean canAccess(long actorTenantId, long targetTenantId,
            SupportSession supportSession, String requiredPermission, Instant now) {
        if (actorTenantId > 0 && actorTenantId == targetTenantId) {
            return true;
        }
        if (supportSession == null || requiredPermission == null || now == null) {
            return false;
        }
        Objects.requireNonNull(supportSession.tenantId(), "supportSession.tenantId");
        return supportSession.tenantId().value() == targetTenantId
                && supportSession.grants(requiredPermission, now);
    }
}
