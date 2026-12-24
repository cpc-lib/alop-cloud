package com.company.alop.tenant.domain.config;

import com.company.alop.tenant.domain.model.TenantId;
import java.time.Instant;
import java.util.Objects;

/** Domain model representing a key-value entry in {@code tenant_config}. */
public final class TenantConfigEntry {
    private final TenantId tenantId;
    private final String configKey;
    private final String configValue;
    private final String category;
    private final boolean encrypted;
    private final long version;
    private final Instant updatedAt;

    public TenantConfigEntry(TenantId tenantId, String configKey, String configValue,
            String category, boolean encrypted, long version, Instant updatedAt) {
        this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
        this.configKey = TenantConfigKey.requireValid(configKey);
        this.configValue = Objects.requireNonNull(configValue, "configValue");
        this.category = (category == null || category.isBlank()) ? "GENERAL" : category.trim().toUpperCase();
        this.encrypted = encrypted;
        if (version < 0) {
            throw new IllegalArgumentException("version must be non-negative");
        }
        this.version = version;
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public TenantConfigEntry withValue(String newValue, boolean newEncrypted, Instant changedAt) {
        return new TenantConfigEntry(tenantId, configKey, newValue, category,
                newEncrypted, version + 1, changedAt);
    }

    public TenantId tenantId() { return tenantId; }
    public String configKey() { return configKey; }
    public String configValue() { return configValue; }
    public String category() { return category; }
    public boolean encrypted() { return encrypted; }
    public long version() { return version; }
    public Instant updatedAt() { return updatedAt; }
}
