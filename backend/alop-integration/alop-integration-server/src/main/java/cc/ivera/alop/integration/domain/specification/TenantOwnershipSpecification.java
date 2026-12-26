package cc.ivera.alop.integration.domain.specification;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.integration.domain.model.IntegrationErrorCodes;

/** Enforces strict tenant ownership checks across integration aggregates. */
public final class TenantOwnershipSpecification {

    private TenantOwnershipSpecification() {
    }

    public static void requireSameTenant(long expectedTenantId, long actualTenantId) {
        if (expectedTenantId <= 0 || actualTenantId <= 0 || expectedTenantId != actualTenantId) {
            throw new BusinessException(IntegrationErrorCodes.TENANT_SCOPE_MISMATCH);
        }
    }

    public static boolean isSatisfiedBy(long expectedTenantId, long actualTenantId) {
        return expectedTenantId > 0 && actualTenantId > 0 && expectedTenantId == actualTenantId;
    }
}
