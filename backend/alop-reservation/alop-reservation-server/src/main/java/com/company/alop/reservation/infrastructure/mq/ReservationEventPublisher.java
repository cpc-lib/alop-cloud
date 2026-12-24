package com.company.alop.reservation.infrastructure.mq;

import com.company.alop.reservation.api.dto.ReservationEventPayload;
import com.company.alop.reservation.api.event.ReservationEventType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Publisher abstraction mapping reservation event types to canonical MQ routing keys. */
public interface ReservationEventPublisher {

  String ROUTING_CREATED = "reservation.created";
  String ROUTING_CONFIRMED = "reservation.confirmed";
  String ROUTING_EXPIRED = "reservation.expired";
  String ROUTING_CONVERTED = "reservation.converted";
  String ROUTING_EXPIRING_REMINDER = "asset.reservation.expiring.v1";

  void publish(ReservationOutboxEvent event);

  static String routingKeyFor(ReservationEventType type) {
    Objects.requireNonNull(type, "type must not be null");
    return switch (type) {
      case RESERVATION_CREATED -> ROUTING_CREATED;
      case RESERVATION_CONFIRMED -> ROUTING_CONFIRMED;
      case RESERVATION_EXPIRED -> ROUTING_EXPIRED;
      case RESERVATION_CONVERTED -> ROUTING_CONVERTED;
    };
  }

  static ReservationOutboxEvent toOutboxEvent(ReservationEventPayload payload, Instant createdAt) {
    Objects.requireNonNull(payload, "payload must not be null");
    return new ReservationOutboxEvent(
        payload.eventId(),
        routingKeyFor(payload.eventType()),
        payload.tenantId(),
        payload.reservationId(),
        payload,
        createdAt);
  }

  /** Thread-safe in-memory collector suitable for unit tests and local staging. */
  final class InMemoryPublisher implements ReservationEventPublisher {
    private final List<ReservationOutboxEvent> published = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void publish(ReservationOutboxEvent event) {
      Objects.requireNonNull(event, "event must not be null");
      published.add(event);
    }

    public List<ReservationOutboxEvent> events() {
      synchronized (published) {
        return List.copyOf(published);
      }
    }
  }
}
