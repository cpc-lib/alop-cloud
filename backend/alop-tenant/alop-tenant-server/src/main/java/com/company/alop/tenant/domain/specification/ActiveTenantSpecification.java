package com.company.alop.tenant.domain.specification;

import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;

/** Matches tenants currently in {@code ACTIVE} state. */
public final class ActiveTenantSpecification implements TenantSpecification {
    public static final ActiveTenantSpecification INSTANCE = new ActiveTenantSpecification();

    @Override
    public boolean isSatisfiedBy(Tenant tenant) {
        return tenant != null && tenant.status() == TenantStatus.ACTIVE;
    }
}
