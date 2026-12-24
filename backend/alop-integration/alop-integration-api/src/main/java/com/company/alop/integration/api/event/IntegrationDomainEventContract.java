package com.company.alop.integration.api.event;

import java.time.Instant;

/** Common contract for integration domain events published across services. */
public interface IntegrationDomainEventContract {
    String eventId();
    long tenantId();
    String eventType();
    Instant occurredAt();
}
