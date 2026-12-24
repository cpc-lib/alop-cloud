package com.company.alop.workflow.domain.event;

import java.time.Instant;

/** Domain event raised when a {@code TaskProjection} is completed. */
public record TaskProjectionCompletedDomainEvent(
        String eventId,
        long tenantId,
        String instanceId,
        long taskId,
        long actorId,
        String decision,
        String comment,
        Instant occurredAt) implements WorkflowDomainEvent {}
