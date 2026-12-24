package com.company.alop.tenant.domain.model;

/** Strongly-typed immutable Tenant identifier. */
public record TenantId(long value) {
    public TenantId {
        if (value <= 0) {
            throw new IllegalArgumentException("TenantId must be positive");
        }
    }

    public static TenantId of(long value) {
        return new TenantId(value);
    }

    @Override
    public String toString() {
        return Long.toString(value);
    }
}
