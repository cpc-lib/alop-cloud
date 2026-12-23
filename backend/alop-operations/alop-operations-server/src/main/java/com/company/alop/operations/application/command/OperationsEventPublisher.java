package com.company.alop.operations.application.command;

import com.company.alop.operations.domain.event.DomainEvent;
import java.util.List;

/** Application port for durable operations event publication. */
@FunctionalInterface
public interface OperationsEventPublisher {

  void publish(List<DomainEvent> events);

  static OperationsEventPublisher noop() {
    return events -> {};
  }
}
