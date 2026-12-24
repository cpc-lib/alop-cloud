package com.company.alop.organization.domain.event;

import java.time.Instant;

/**
 * Marker interface for pure domain events emitted inside {@code alop-organization}.
 */
public interface DomainEvent {

  long tenantId();

  Instant occurredAt();
}
