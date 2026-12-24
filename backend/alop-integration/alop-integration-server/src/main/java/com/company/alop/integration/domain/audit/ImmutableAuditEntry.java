package com.company.alop.integration.domain.audit;

import java.time.Instant;
import java.util.Objects;

/** Immutable audit trail entry for security and integration state-changing commands. */
public record ImmutableAuditEntry(
        long id,
        long tenantId,
        Long operatorId,
        String businessType,
        long businessId,
        String action,
        String reason,
        String traceId,
        Instant createdAt) {

    public ImmutableAuditEntry {
        if (id <= 0 || tenantId <= 0 || businessId <= 0) {
            throw new IllegalArgumentException("id, tenantId, and businessId must be positive");
        }
        if (businessType == null || businessType.isBlank()) {
            throw new IllegalArgumentException("businessType must not be blank");
        }
        if (action == null || action.isBlank()) {
            throw new IllegalArgumentException("action must not be blank");
        }
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
