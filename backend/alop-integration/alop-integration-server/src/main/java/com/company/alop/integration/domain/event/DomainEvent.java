package com.company.alop.integration.domain.event;

import java.time.Instant;

/** Marker interface for internal integration domain events. */
public interface DomainEvent {
    String eventId();
    long tenantId();
    Instant occurredAt();
}
