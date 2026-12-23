package com.company.alop.agreement.application.handler;

import com.company.alop.agreement.domain.event.DomainEvent;
import java.util.List;

/** Outbound event port; production adapter writes the Outbox in the local transaction. */
@FunctionalInterface
public interface AgreementEventPublisher {

  void publish(List<DomainEvent> events);

  static AgreementEventPublisher noop() {
    return events -> {};
  }
}
