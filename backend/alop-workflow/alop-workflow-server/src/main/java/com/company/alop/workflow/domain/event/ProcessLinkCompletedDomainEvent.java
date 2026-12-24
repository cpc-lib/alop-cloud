package com.company.alop.workflow.domain.event;

import java.time.Instant;

/** Domain event raised when a {@code BusinessProcessLink} transitions to a terminal status. */
public record ProcessLinkCompletedDomainEvent(
        String eventId,
        long tenantId,
        String instanceId,
        String processKey,
        int processVersion,
        String businessType,
        long businessId,
        String finalStatus,
        Instant occurredAt) implements WorkflowDomainEvent {}
