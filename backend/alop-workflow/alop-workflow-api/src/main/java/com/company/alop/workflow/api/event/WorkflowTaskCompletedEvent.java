package com.company.alop.workflow.api.event;

import java.time.Instant;

/** Integration event emitted when an approval task is completed. */
public record WorkflowTaskCompletedEvent(
        String eventId,
        long tenantId,
        long taskId,
        String instanceId,
        long actorId,
        String decision,
        String comment,
        Instant occurredAt) {}
