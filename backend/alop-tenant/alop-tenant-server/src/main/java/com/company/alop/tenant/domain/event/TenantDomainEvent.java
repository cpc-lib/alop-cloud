package com.company.alop.tenant.domain.event;

import com.company.alop.tenant.api.event.TenantEventType;
import java.time.Instant;

/** Sealed base contract for pure Tenant domain events. */
public sealed interface TenantDomainEvent
        permits TenantCreatedEvent, TenantSuspendedEvent, TenantResumedEvent,
        TenantTerminatedEvent, TenantRouteChangedEvent {
    String eventId();
    long tenantId();
    TenantEventType eventType();
    Instant occurredAt();
}
