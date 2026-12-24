package com.company.alop.tenant.domain.specification;

import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;

/** Matches tenants eligible to transition into {@code TERMINATING}. */
public final class TerminationEligibleSpecification implements TenantSpecification {
    public static final TerminationEligibleSpecification INSTANCE = new TerminationEligibleSpecification();

    @Override
    public boolean isSatisfiedBy(Tenant tenant) {
        if (tenant == null) {
            return false;
        }
        TenantStatus status = tenant.status();
        return status == TenantStatus.ACTIVE
                || status == TenantStatus.SUSPENDED
                || status == TenantStatus.EXPIRED;
    }
}
