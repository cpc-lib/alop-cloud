package com.company.alop.tenant.domain.plan;

import com.company.alop.tenant.domain.tenant.TenantDefaults;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;

/** Aggregate root representing {@code tenant_package} capabilities and default quotas. */
public final class TenantPackage {
    private final long id;
    private final String packageCode;
    private final String packageName;
    private TenantPackageStatus status;
    private final Set<String> capabilities;
    private final Map<String, Long> defaultQuotas;
    private final int maxDurationDays;
    private long version;

    public TenantPackage(long id, String packageCode, String packageName, TenantPackageStatus status,
            Set<String> capabilities, Map<String, Long> defaultQuotas, int maxDurationDays, long version) {
        if (id <= 0) {
            throw new IllegalArgumentException("TenantPackage id must be positive");
        }
        this.id = id;
        this.packageCode = TenantDefaults.requirePackageCode(packageCode);
        this.packageName = (packageName == null || packageName.isBlank()) ? packageCode : packageName.trim();
        this.status = Objects.requireNonNull(status, "status");
        this.capabilities = capabilities == null ? Set.of() : Set.copyOf(capabilities);
        this.defaultQuotas = defaultQuotas == null ? Map.of() : Map.copyOf(defaultQuotas);
        if (maxDurationDays < 0) {
            throw new IllegalArgumentException("maxDurationDays must be non-negative");
        }
        this.maxDurationDays = maxDurationDays;
        if (version < 0) {
            throw new IllegalArgumentException("version must be non-negative");
        }
        this.version = version;
    }

    public void activate() {
        if (status != TenantPackageStatus.DRAFT) {
            throw new IllegalStateException("Only DRAFT package can be activated");
        }
        status = TenantPackageStatus.ACTIVE;
        version++;
    }

    public void deprecate() {
        if (status != TenantPackageStatus.ACTIVE) {
            throw new IllegalStateException("Only ACTIVE package can be deprecated");
        }
        status = TenantPackageStatus.DEPRECATED;
        version++;
    }

    public boolean isActive() {
        return status == TenantPackageStatus.ACTIVE;
    }

    public boolean supportsFeature(String featureKey) {
        return featureKey != null && capabilities.contains(featureKey);
    }

    public OptionalLong quotaLimit(String quotaKey) {
        if (quotaKey == null || !defaultQuotas.containsKey(quotaKey)) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(defaultQuotas.get(quotaKey));
    }

    public long id() { return id; }
    public String packageCode() { return packageCode; }
    public String packageName() { return packageName; }
    public TenantPackageStatus status() { return status; }
    public Set<String> capabilities() { return capabilities; }
    public Map<String, Long> defaultQuotas() { return defaultQuotas; }
    public int maxDurationDays() { return maxDurationDays; }
    public long version() { return version; }
}
