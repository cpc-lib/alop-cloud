package com.company.alop.workflow.domain.event;

import java.time.Instant;

/** Domain event raised when a new {@code BusinessProcessLink} is started. */
public record ProcessLinkStartedDomainEvent(
        String eventId,
        long tenantId,
        String instanceId,
        String processKey,
        int processVersion,
        String businessType,
        long businessId,
        long starterId,
        Instant occurredAt) implements WorkflowDomainEvent {}
