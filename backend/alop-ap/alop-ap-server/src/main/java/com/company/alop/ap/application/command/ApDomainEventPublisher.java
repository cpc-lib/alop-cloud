package com.company.alop.ap.application.command;

import com.company.alop.ap.domain.event.ApDomainEvent;

/** Port for reliably publishing AP domain events (e.g., via local-TX Outbox). */
@FunctionalInterface
public interface ApDomainEventPublisher {
  void publish(ApDomainEvent event);
}
