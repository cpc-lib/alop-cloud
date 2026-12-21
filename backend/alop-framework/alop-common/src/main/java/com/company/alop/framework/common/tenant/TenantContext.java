package com.company.alop.framework.common.tenant;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;

/**
 * Authenticated tenant membership execution context.
 * Only the security boundary may construct it; background provisioning uses
 * {@link com.company.alop.framework.common.messaging.InternalEventContext} instead.
 */
public final class TenantContext {
    private final long tenantId;
    private final long membershipId;
    private final long userId;

    public TenantContext(long tenantId, long membershipId, long userId) {
        if (tenantId <= 0 || membershipId <= 0 || userId <= 0) {
            throw new IllegalArgumentException("Tenant context identities must be positive");
        }
        this.tenantId = tenantId;
        this.membershipId = membershipId;
        this.userId = userId;
    }

    public long tenantId() {
        return tenantId;
    }

    public long membershipId() {
        return membershipId;
    }

    public long userId() {
        return userId;
    }

    public void requireTenant(long expectedTenantId) {
        if (tenantId != expectedTenantId) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
    }
}
