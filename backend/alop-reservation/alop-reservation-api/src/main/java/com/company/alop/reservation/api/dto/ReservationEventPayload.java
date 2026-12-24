package com.company.alop.reservation.api.dto;

import com.company.alop.reservation.api.event.ReservationEventType;
import java.time.Instant;
import java.util.Objects;

/** Transport payload for reservation domain events published through Outbox/MQ. */
public record ReservationEventPayload(
    String eventId,
    ReservationEventType eventType,
    long tenantId,
    long reservationId,
    String reservationNo,
    int aggregateVersion,
    Long agreementId,
    Instant occurredAt) {

  public ReservationEventPayload {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    Objects.requireNonNull(eventType, "eventType must not be null");
    if (tenantId <= 0 || reservationId <= 0 || aggregateVersion < 0) {
      throw new IllegalArgumentException("event identifiers are invalid");
    }
    if (reservationNo == null || reservationNo.isBlank()) {
      throw new IllegalArgumentException("reservationNo must not be blank");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }
}
