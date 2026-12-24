package com.company.alop.workflow.domain.event;

import java.time.Instant;

/** Sealed base type for workflow domain events emitted by state transitions. */
public sealed interface WorkflowDomainEvent
        permits ProcessLinkStartedDomainEvent,
                TaskProjectionCompletedDomainEvent,
                ProcessLinkCompletedDomainEvent {

    String eventId();

    long tenantId();

    String instanceId();

    Instant occurredAt();
}
