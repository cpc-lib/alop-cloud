package com.company.alop.workflow.api.event;

import java.time.Instant;

/** Integration event emitted when a workflow process link is started. */
public record WorkflowProcessStartedEvent(
        String eventId,
        long tenantId,
        String instanceId,
        String processKey,
        int processVersion,
        String businessType,
        long businessId,
        long starterId,
        Instant occurredAt) {}
