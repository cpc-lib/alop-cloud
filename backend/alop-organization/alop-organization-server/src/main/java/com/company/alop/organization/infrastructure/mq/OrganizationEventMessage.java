package com.company.alop.organization.infrastructure.mq;

import com.company.alop.organization.api.event.OrganizationEvent;
import java.time.Instant;
import java.util.Objects;

/**
 * Transport envelope wrapping an {@link OrganizationEvent} for message broker publication.
 */
public record OrganizationEventMessage(
    String eventId,
    String routingKey,
    long tenantId,
    Instant occurredAt,
    OrganizationEvent payload) {

  public OrganizationEventMessage {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    if (routingKey == null || routingKey.isBlank()) {
      throw new IllegalArgumentException("routingKey must not be blank");
    }
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    Objects.requireNonNull(payload, "payload must not be null");
  }
}
