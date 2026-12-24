package com.company.alop.workflow.api.event;

import java.time.Instant;

/** Integration event emitted when a workflow process link reaches a terminal status. */
public record WorkflowProcessCompletedEvent(
        String eventId,
        long tenantId,
        String instanceId,
        String processKey,
        int processVersion,
        String businessType,
        long businessId,
        String finalStatus,
        Instant occurredAt) {}
