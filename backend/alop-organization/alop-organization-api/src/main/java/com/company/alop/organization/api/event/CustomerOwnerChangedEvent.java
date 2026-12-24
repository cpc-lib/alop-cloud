package com.company.alop.organization.api.event;

import java.time.Instant;
import java.util.Objects;

/**
 * Integration event matching V7.0 SPEC {@code CustomerOwnerChanged}.
 */
public record CustomerOwnerChangedEvent(
    String eventId,
    long tenantId,
    long customerId,
    Long oldOwnerId,
    Long newOwnerId,
    String reason,
    long changedBy,
    Instant occurredAt) implements OrganizationEvent {

  public static final String EVENT_TYPE = "CustomerOwnerChanged";

  public CustomerOwnerChangedEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (customerId <= 0) {
      throw new IllegalArgumentException("customerId must be positive");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public String eventType() {
    return EVENT_TYPE;
  }
}
