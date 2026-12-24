package com.company.alop.organization.api.event;

import java.time.Instant;

/**
 * Sealed integration event contract emitted by {@code alop-organization}.
 */
public sealed interface OrganizationEvent
    permits CustomerOwnerChangedEvent, ResourceOwnerChangedEvent, OrganizationStructureChangedEvent {

  String eventId();

  long tenantId();

  Instant occurredAt();

  String eventType();
}
