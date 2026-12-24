package com.company.alop.organization.domain.event;

import java.time.Instant;

/**
 * Domain event raised when non-customer resource ownership changes.
 */
public record ResourceOwnerChangedDomainEvent(
    long tenantId,
    String resourceType,
    long resourceId,
    Long oldOwnerId,
    Long newOwnerId,
    String reason,
    long changedBy,
    Instant occurredAt) implements DomainEvent {
}
