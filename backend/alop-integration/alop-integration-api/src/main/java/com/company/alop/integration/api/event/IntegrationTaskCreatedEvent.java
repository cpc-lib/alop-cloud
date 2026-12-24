package com.company.alop.integration.api.event;

import java.time.Instant;

/** Event emitted when a new IntegrationTask is created (e.g. DLQ or partial failure compensation). */
public record IntegrationTaskCreatedEvent(
        String eventId,
        long tenantId,
        long taskId,
        String taskType,
        String businessType,
        Long businessId,
        String sourceEventId,
        Instant occurredAt) implements IntegrationDomainEventContract {

    public static final String EVENT_TYPE = "IntegrationTaskCreated";

    @Override
    public String eventType() {
        return EVENT_TYPE;
    }
}
