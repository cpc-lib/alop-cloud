package com.company.alop.reservation.domain.event;

import com.company.alop.reservation.api.event.ReservationEventType;
import java.time.Instant;
import java.util.Objects;

public record ReservationEvent(
    String eventId,
    long tenantId,
    long reservationId,
    int aggregateVersion,
    ReservationEventType type,
    Instant occurredAt) {

  public ReservationEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    if (tenantId <= 0 || reservationId <= 0 || aggregateVersion < 0) {
      throw new IllegalArgumentException("event identifiers are invalid");
    }
    Objects.requireNonNull(type, "type must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }
}
