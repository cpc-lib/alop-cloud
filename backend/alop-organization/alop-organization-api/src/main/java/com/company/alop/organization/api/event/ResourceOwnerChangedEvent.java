package com.company.alop.organization.api.event;

import java.time.Instant;
import java.util.Objects;

/**
 * Integration event matching V7.0 SPEC {@code ResourceOwnerChanged}.
 */
public record ResourceOwnerChangedEvent(
    String eventId,
    long tenantId,
    String resourceType,
    long resourceId,
    Long oldOwnerId,
    Long newOwnerId,
    String reason,
    long changedBy,
    Instant occurredAt) implements OrganizationEvent {

  public static final String EVENT_TYPE = "ResourceOwnerChanged";

  public ResourceOwnerChangedEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (resourceType == null || resourceType.isBlank()) {
      throw new IllegalArgumentException("resourceType must not be blank");
    }
    if (resourceId <= 0) {
      throw new IllegalArgumentException("resourceId must be positive");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public String eventType() {
    return EVENT_TYPE;
  }
}
