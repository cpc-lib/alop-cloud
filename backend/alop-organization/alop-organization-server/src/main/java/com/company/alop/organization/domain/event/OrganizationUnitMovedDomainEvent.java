package com.company.alop.organization.domain.event;

import java.time.Instant;

/**
 * Domain event raised when an organization unit is reparented.
 */
public record OrganizationUnitMovedDomainEvent(
    long tenantId,
    long orgUnitId,
    Long previousParentId,
    Long newParentId,
    Instant occurredAt) implements DomainEvent {
}
