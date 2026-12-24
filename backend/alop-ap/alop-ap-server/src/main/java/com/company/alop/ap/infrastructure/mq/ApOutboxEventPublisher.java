package com.company.alop.ap.infrastructure.mq;

import com.company.alop.ap.application.command.ApDomainEventPublisher;
import com.company.alop.ap.domain.event.ApDomainEvent;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Lightweight Outbox-ready implementation of {@link ApDomainEventPublisher} recording
 * published AP domain events with their canonical routing key and tenant scope.
 */
public class ApOutboxEventPublisher implements ApDomainEventPublisher {

  public record OutboxRecord(
      String eventId,
      long tenantId,
      String routingKey,
      ApDomainEvent event) {}

  private final List<OutboxRecord> records = new CopyOnWriteArrayList<>();

  @Override
  public void publish(ApDomainEvent event) {
    Objects.requireNonNull(event, "event must not be null");
    records.add(new OutboxRecord(
        event.eventId(),
        event.tenantId(),
        event.eventType().routingKey(),
        event));
  }

  public List<OutboxRecord> records() {
    return List.copyOf(records);
  }

  public void clear() {
    records.clear();
  }
}
