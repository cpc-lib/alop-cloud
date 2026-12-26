package cc.ivera.alop.tenant.domain.feature;

import cc.ivera.alop.tenant.domain.plan.TenantPackage;
import cc.ivera.alop.tenant.domain.tenant.Tenant;
import java.util.Objects;

/**
 * Enforces the ALOP V7.0 invariant:
 * package capability AND tenant feature flag determines feature availability.
 */
public final class TenantFeatureEvaluator {
    private TenantFeatureEvaluator() {
    }

    public static boolean isFeatureAvailable(Tenant tenant, TenantPackage tenantPackage,
            TenantFeatureFlag featureFlag) {
        Objects.requireNonNull(tenant, "tenant");
        Objects.requireNonNull(tenantPackage, "tenantPackage");
        if (featureFlag == null) {
            return false;
        }
        if (featureFlag.tenantId().value() != tenant.id()) {
            return false;
        }
        if (!tenant.acceptsBusinessTraffic() || !tenantPackage.isActive()) {
            return false;
        }
        if (tenant.packageId() == null || tenant.packageId() != tenantPackage.id()) {
            return false;
        }
        return tenantPackage.supportsFeature(featureFlag.featureKey()) && featureFlag.enabled();
    }
}
