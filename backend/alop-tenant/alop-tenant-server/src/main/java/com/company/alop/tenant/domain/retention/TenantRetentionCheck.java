package com.company.alop.tenant.domain.retention;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/** Evaluates whether retention and export prerequisites permit final termination. */
public record TenantRetentionCheck(
        boolean allowed,
        String blockingReason) {

    public static TenantRetentionCheck evaluate(TenantRetentionPolicy policy, Instant terminationRequestedAt,
            boolean exportCompleted, Instant now) {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(terminationRequestedAt, "terminationRequestedAt");
        Objects.requireNonNull(now, "now");

        if (policy.legalHold()) {
            return new TenantRetentionCheck(false, "LEGAL_HOLD_ACTIVE");
        }
        if (policy.exportRequired() && !exportCompleted) {
            return new TenantRetentionCheck(false, "EXPORT_NOT_COMPLETED");
        }
        Instant earliestFinalize = terminationRequestedAt.plus(policy.retentionDays(), ChronoUnit.DAYS);
        if (now.isBefore(earliestFinalize)) {
            return new TenantRetentionCheck(false, "RETENTION_WINDOW_OPEN");
        }
        return new TenantRetentionCheck(true, null);
    }
}
