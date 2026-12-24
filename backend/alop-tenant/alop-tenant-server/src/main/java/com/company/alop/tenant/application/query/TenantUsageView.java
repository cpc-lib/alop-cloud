package com.company.alop.tenant.application.query;

import java.util.Map;
import java.util.Set;

/** Read projection returning quota consumption and enabled features for a tenant. */
public record TenantUsageView(
        long tenantId,
        String status,
        Map<String, Long> quotaUsed,
        Map<String, Long> quotaLimits,
        Set<String> enabledFeatures) {

    public TenantUsageView {
        quotaUsed = quotaUsed == null ? Map.of() : Map.copyOf(quotaUsed);
        quotaLimits = quotaLimits == null ? Map.of() : Map.copyOf(quotaLimits);
        enabledFeatures = enabledFeatures == null ? Set.of() : Set.copyOf(enabledFeatures);
    }
}
