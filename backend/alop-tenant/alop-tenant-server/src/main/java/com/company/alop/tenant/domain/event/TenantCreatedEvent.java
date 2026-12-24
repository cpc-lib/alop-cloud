package com.company.alop.tenant.domain.event;

import com.company.alop.tenant.api.event.TenantEventType;
import java.time.Instant;
import java.util.Objects;

/** Produced when a new Tenant is created in {@code CREATING} state. */
public record TenantCreatedEvent(
        String eventId,
        long tenantId,
        String tenantCode,
        String tenantName,
        Long packageId,
        Instant occurredAt) implements TenantDomainEvent {

    public TenantCreatedEvent {
        if (eventId == null || eventId.isBlank() || tenantId <= 0) {
            throw new IllegalArgumentException("eventId and positive tenantId are required");
        }
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    @Override
    public TenantEventType eventType() {
        return TenantEventType.TENANT_CREATED;
    }
}
