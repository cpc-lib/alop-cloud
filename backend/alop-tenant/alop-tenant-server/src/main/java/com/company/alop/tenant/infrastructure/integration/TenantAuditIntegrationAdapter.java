package com.company.alop.tenant.infrastructure.integration;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Formats structured audit records for high-risk tenant mutations. */
public final class TenantAuditIntegrationAdapter {
    public record AuditRecord(
            String action,
            long tenantId,
            long operatorId,
            String reason,
            Instant occurredAt,
            Map<String, Object> metadata) {
    }

    public AuditRecord buildRecord(String action, long tenantId, long operatorId,
            String reason, Instant occurredAt, Map<String, Object> extraMetadata) {
        if (action == null || action.isBlank()) {
            throw new IllegalArgumentException("action is required");
        }
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        Objects.requireNonNull(occurredAt, "occurredAt");
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (extraMetadata != null) {
            metadata.putAll(extraMetadata);
        }
        return new AuditRecord(action.trim(), tenantId, operatorId,
                reason == null ? "" : reason.trim(), occurredAt, Map.copyOf(metadata));
    }
}
