package com.company.alop.tenant.domain.specification;

import com.company.alop.tenant.domain.feature.TenantFeatureEvaluator;
import com.company.alop.tenant.domain.feature.TenantFeatureFlag;
import com.company.alop.tenant.domain.plan.TenantPackage;
import com.company.alop.tenant.domain.tenant.Tenant;
import java.util.Objects;

/** Specification verifying package capability AND tenant feature flag availability. */
public final class FeatureAvailableSpecification implements TenantSpecification {
    private final TenantPackage tenantPackage;
    private final TenantFeatureFlag featureFlag;

    public FeatureAvailableSpecification(TenantPackage tenantPackage, TenantFeatureFlag featureFlag) {
        this.tenantPackage = Objects.requireNonNull(tenantPackage, "tenantPackage");
        this.featureFlag = Objects.requireNonNull(featureFlag, "featureFlag");
    }

    @Override
    public boolean isSatisfiedBy(Tenant tenant) {
        return tenant != null && TenantFeatureEvaluator.isFeatureAvailable(tenant, tenantPackage, featureFlag);
    }
}
