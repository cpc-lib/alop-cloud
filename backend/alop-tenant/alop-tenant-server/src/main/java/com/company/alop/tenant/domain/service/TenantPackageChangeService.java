package com.company.alop.tenant.domain.service;

import com.company.alop.tenant.domain.plan.TenantPackage;
import com.company.alop.tenant.domain.quota.TenantQuota;
import com.company.alop.tenant.domain.quota.TenantQuotaPolicy;
import com.company.alop.tenant.domain.tenant.Tenant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;

/** Pure domain service validating package changes against current quota consumption. */
public final class TenantPackageChangeService {
    public record PackageChangePlan(
            long tenantId,
            long targetPackageId,
            Set<String> featuresToGrant,
            Set<String> featuresToRevoke,
            Map<String, Long> quotaUpdates) {
    }

    public PackageChangePlan planChange(Tenant tenant, TenantPackage currentPackage,
            TenantPackage targetPackage, List<TenantQuota> currentQuotas) {
        Objects.requireNonNull(tenant, "tenant");
        Objects.requireNonNull(targetPackage, "targetPackage");
        if (!tenant.acceptsBusinessTraffic()) {
            throw new IllegalStateException("Tenant must be ACTIVE to change package");
        }
        if (!targetPackage.isActive()) {
            throw new IllegalStateException("Target package must be ACTIVE");
        }

        Map<String, Long> quotaUpdates = new LinkedHashMap<>();
        if (currentQuotas != null) {
            for (TenantQuota quota : currentQuotas) {
                if (quota.tenantId().value() != tenant.id()) {
                    throw new IllegalArgumentException("Cross-tenant quota detected");
                }
                OptionalLong newLimit = targetPackage.quotaLimit(quota.quotaKey());
                if (newLimit.isPresent()) {
                    long limit = newLimit.getAsLong();
                    if (!TenantQuotaPolicy.withinPackageLimit(limit, quota.usedValue())) {
                        throw new IllegalStateException(
                                "Current usage exceeds target package quota for key: " + quota.quotaKey());
                    }
                    quotaUpdates.put(quota.quotaKey(), limit);
                }
            }
        }

        Set<String> oldCaps = currentPackage == null ? Set.of() : currentPackage.capabilities();
        Set<String> newCaps = targetPackage.capabilities();

        Set<String> toGrant = new LinkedHashSet<>(newCaps);
        toGrant.removeAll(oldCaps);

        Set<String> toRevoke = new LinkedHashSet<>(oldCaps);
        toRevoke.removeAll(newCaps);

        return new PackageChangePlan(tenant.id(), targetPackage.id(),
                Set.copyOf(toGrant), Set.copyOf(toRevoke), Map.copyOf(quotaUpdates));
    }
}
