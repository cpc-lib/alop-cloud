package com.company.alop.iam.domain.event;

import java.time.Instant;
import java.util.Objects;

/** Domain event emitted when a tenant membership is suspended or leaves the tenant. */
public record MembershipDisabledEvent(
    String eventId,
    long tenantId,
    long membershipId,
    long userId,
    String targetStatus,
    String reason,
    Instant occurredAt) implements IamDomainEvent {

  public static final String EVENT_TYPE = "iam.membership.disabled.v1";

  public MembershipDisabledEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId is required");
    }
    if (tenantId <= 0 || membershipId <= 0 || userId <= 0) {
      throw new IllegalArgumentException("tenantId, membershipId, and userId must be positive");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public String eventType() {
    return EVENT_TYPE;
  }
}
