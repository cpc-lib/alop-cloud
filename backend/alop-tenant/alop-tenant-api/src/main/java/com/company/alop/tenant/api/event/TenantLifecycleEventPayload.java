package com.company.alop.tenant.api.event;

import java.time.Instant;
import java.util.Objects;

/** Wire payload for Tenant lifecycle domain events. */
public record TenantLifecycleEventPayload(
        String eventId,
        TenantEventType eventType,
        long tenantId,
        String tenantCode,
        String previousStatus,
        String currentStatus,
        long version,
        String reason,
        long operatorId,
        Instant occurredAt) {

    public TenantLifecycleEventPayload {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId is required");
        }
        Objects.requireNonNull(eventType, "eventType");
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        if (currentStatus == null || currentStatus.isBlank()) {
            throw new IllegalArgumentException("currentStatus is required");
        }
        if (version < 0) {
            throw new IllegalArgumentException("version must be non-negative");
        }
        Objects.requireNonNull(occurredAt, "occurredAt");
    }
}
