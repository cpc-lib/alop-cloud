package com.company.alop.infra.api.event;

import java.time.Instant;

/** Emitted when a new {@code IntegrationTask} is registered (DOMAIN-SPEC Produced Events). */
public record IntegrationTaskCreatedEvent(
        String eventId,
        long tenantId,
        long taskId,
        String taskType,
        String businessRef,
        Instant occurredAt) {
}
