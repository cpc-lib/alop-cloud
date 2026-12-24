package com.company.alop.tenant.domain.event;

import com.company.alop.tenant.api.event.TenantEventType;
import java.time.Instant;
import java.util.Objects;

/** Produced when a TERMINATING Tenant passes closure checks and becomes TERMINATED. */
public record TenantTerminatedEvent(
        String eventId,
        long tenantId,
        String tenantCode,
        String reason,
        long operatorId,
        long version,
        Instant occurredAt) implements TenantDomainEvent {

    public TenantTerminatedEvent {
        if (eventId == null || eventId.isBlank() || tenantId <= 0) {
            throw new IllegalArgumentException("eventId and positive tenantId are required");
        }
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    @Override
    public TenantEventType eventType() {
        return TenantEventType.TENANT_TERMINATED;
    }
}
