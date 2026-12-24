package com.company.alop.tenant.domain.feature;

import com.company.alop.tenant.domain.model.TenantId;
import java.util.Objects;

/** Domain model representing a per-tenant feature toggle in {@code tenant_feature}. */
public final class TenantFeatureFlag {
    private final TenantId tenantId;
    private final String featureKey;
    private boolean enabled;
    private long version;

    public TenantFeatureFlag(TenantId tenantId, String featureKey, boolean enabled, long version) {
        this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
        if (featureKey == null || featureKey.isBlank() || featureKey.trim().length() > 128) {
            throw new IllegalArgumentException("featureKey must be 1-128 characters");
        }
        this.featureKey = featureKey.trim();
        this.enabled = enabled;
        if (version < 0) {
            throw new IllegalArgumentException("version must be non-negative");
        }
        this.version = version;
    }

    public void enable() {
        if (!enabled) {
            enabled = true;
            version++;
        }
    }

    public void disable() {
        if (enabled) {
            enabled = false;
            version++;
        }
    }

    public TenantId tenantId() { return tenantId; }
    public String featureKey() { return featureKey; }
    public boolean enabled() { return enabled; }
    public long version() { return version; }
}
