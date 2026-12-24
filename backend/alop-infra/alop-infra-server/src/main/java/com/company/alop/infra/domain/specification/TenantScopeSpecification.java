package com.company.alop.infra.domain.specification;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.infra.domain.model.InfraErrors;

/** Pure domain specification enforcing strict tenant scope isolation. */
public final class TenantScopeSpecification {

    private TenantScopeSpecification() {
    }

    public static void assertMatches(long actorTenantId, long resourceTenantId) {
        if (actorTenantId <= 0 || resourceTenantId <= 0 || actorTenantId != resourceTenantId) {
            throw new BusinessException(InfraErrors.INFRA_TENANT_MISMATCH);
        }
    }

    public static boolean isSatisfiedBy(long actorTenantId, long resourceTenantId) {
        return actorTenantId > 0 && resourceTenantId > 0 && actorTenantId == resourceTenantId;
    }
}
