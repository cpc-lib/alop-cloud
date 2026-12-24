package com.company.alop.organization.domain.event;

import java.time.Instant;

/**
 * Domain event raised when customer ownership changes.
 */
public record CustomerOwnerChangedDomainEvent(
    long tenantId,
    long customerId,
    Long oldOwnerId,
    Long newOwnerId,
    String reason,
    long changedBy,
    Instant occurredAt) implements DomainEvent {
}
