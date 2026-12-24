package com.company.alop.tenant.domain.quota;

import com.company.alop.tenant.domain.model.TenantId;
import java.util.Objects;

/**
 * Domain model representing {@code tenant_quota} with optimistic versioning.
 * A {@code limitValue} of {@code -1} represents an unlimited quota.
 */
public final class TenantQuota {
    public static final long UNLIMITED = -1L;

    private final TenantId tenantId;
    private final String quotaKey;
    private long limitValue;
    private long usedValue;
    private long version;

    public TenantQuota(TenantId tenantId, String quotaKey, long limitValue, long usedValue, long version) {
        this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
        if (quotaKey == null || quotaKey.isBlank() || quotaKey.trim().length() > 128) {
            throw new IllegalArgumentException("quotaKey must be 1-128 characters");
        }
        this.quotaKey = quotaKey.trim();
        if (limitValue < UNLIMITED) {
            throw new IllegalArgumentException("limitValue must be >= -1");
        }
        if (usedValue < 0) {
            throw new IllegalArgumentException("usedValue must be non-negative");
        }
        if (version < 0) {
            throw new IllegalArgumentException("version must be non-negative");
        }
        this.limitValue = limitValue;
        this.usedValue = usedValue;
        this.version = version;
    }

    public void consume(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("consume amount must be positive");
        }
        if (!TenantQuotaPolicy.canConsume(limitValue, usedValue, amount)) {
            throw new IllegalStateException("Quota exceeded for key: " + quotaKey);
        }
        usedValue += amount;
        version++;
    }

    public void release(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("release amount must be positive");
        }
        usedValue = Math.max(0L, usedValue - amount);
        version++;
    }

    public void updateLimit(long newLimit) {
        if (newLimit < UNLIMITED) {
            throw new IllegalArgumentException("newLimit must be >= -1");
        }
        if (newLimit != UNLIMITED && usedValue > newLimit) {
            throw new IllegalStateException("Cannot shrink quota below current usage for key: " + quotaKey);
        }
        limitValue = newLimit;
        version++;
    }

    public long remaining() {
        return limitValue == UNLIMITED ? Long.MAX_VALUE : Math.max(0L, limitValue - usedValue);
    }

    public boolean isExceeded() {
        return limitValue != UNLIMITED && usedValue > limitValue;
    }

    public boolean isUnlimited() {
        return limitValue == UNLIMITED;
    }

    public TenantId tenantId() { return tenantId; }
    public String quotaKey() { return quotaKey; }
    public long limitValue() { return limitValue; }
    public long usedValue() { return usedValue; }
    public long version() { return version; }
}
