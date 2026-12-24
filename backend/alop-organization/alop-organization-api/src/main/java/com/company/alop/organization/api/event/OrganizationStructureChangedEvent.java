package com.company.alop.organization.api.event;

import java.time.Instant;
import java.util.Objects;

/**
 * Integration event emitted when an organization unit is created, moved, or changes lifecycle status.
 */
public record OrganizationStructureChangedEvent(
    String eventId,
    long tenantId,
    long orgUnitId,
    Long previousParentId,
    Long newParentId,
    String changeType,
    Instant occurredAt) implements OrganizationEvent {

  public static final String EVENT_TYPE = "OrganizationStructureChanged";

  public OrganizationStructureChangedEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (orgUnitId <= 0) {
      throw new IllegalArgumentException("orgUnitId must be positive");
    }
    if (changeType == null || changeType.isBlank()) {
      throw new IllegalArgumentException("changeType must not be blank");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public String eventType() {
    return EVENT_TYPE;
  }
}
