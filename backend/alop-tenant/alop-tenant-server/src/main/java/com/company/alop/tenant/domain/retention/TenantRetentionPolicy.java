package com.company.alop.tenant.domain.retention;

/** Data retention rules governing export and archival before tenant termination. */
public record TenantRetentionPolicy(
        int retentionDays,
        boolean exportRequired,
        boolean legalHold) {

    public TenantRetentionPolicy {
        if (retentionDays < 0) {
            throw new IllegalArgumentException("retentionDays must be non-negative");
        }
    }

    public static TenantRetentionPolicy standard() {
        return new TenantRetentionPolicy(30, true, false);
    }
}
