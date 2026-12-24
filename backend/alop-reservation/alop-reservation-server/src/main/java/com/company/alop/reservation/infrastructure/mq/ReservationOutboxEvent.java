package com.company.alop.reservation.infrastructure.mq;

import com.company.alop.reservation.api.dto.ReservationEventPayload;
import java.time.Instant;
import java.util.Objects;

/** Immutable outbox message envelope for reliable reservation event publication. */
public record ReservationOutboxEvent(
    String eventId,
    String routingKey,
    long tenantId,
    long aggregateId,
    ReservationEventPayload payload,
    Instant createdAt) {

  public ReservationOutboxEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    if (routingKey == null || routingKey.isBlank()) {
      throw new IllegalArgumentException("routingKey must not be blank");
    }
    if (tenantId <= 0 || aggregateId <= 0) {
      throw new IllegalArgumentException("tenantId and aggregateId must be positive");
    }
    Objects.requireNonNull(payload, "payload must not be null");
    Objects.requireNonNull(createdAt, "createdAt must not be null");
  }
}
