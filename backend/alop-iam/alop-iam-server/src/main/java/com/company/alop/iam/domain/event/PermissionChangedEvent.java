package com.company.alop.iam.domain.event;

import java.time.Instant;
import java.util.Objects;

/** Domain event emitted when role permissions or role assignments change inside a tenant. */
public record PermissionChangedEvent(
    String eventId,
    long tenantId,
    long roleId,
    Long membershipId,
    String changeType,
    Instant occurredAt) implements IamDomainEvent {

  public static final String EVENT_TYPE = "iam.permission.changed.v1";

  public PermissionChangedEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId is required");
    }
    if (tenantId <= 0 || roleId <= 0) {
      throw new IllegalArgumentException("tenantId and roleId must be positive");
    }
    if (changeType == null || changeType.isBlank()) {
      throw new IllegalArgumentException("changeType is required");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public String eventType() {
    return EVENT_TYPE;
  }
}
