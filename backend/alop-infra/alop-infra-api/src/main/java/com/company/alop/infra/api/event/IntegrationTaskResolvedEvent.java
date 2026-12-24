package com.company.alop.infra.api.event;

import com.company.alop.infra.api.enums.IntegrationTaskStatus;
import java.time.Instant;

/** Emitted when an {@code IntegrationTask} reaches a terminal state ({@code RESOLVED} or {@code CANCELLED}). */
public record IntegrationTaskResolvedEvent(
        String eventId,
        long tenantId,
        long taskId,
        IntegrationTaskStatus finalStatus,
        Long resolvedBy,
        String resolutionNote,
        Instant occurredAt) {
}
