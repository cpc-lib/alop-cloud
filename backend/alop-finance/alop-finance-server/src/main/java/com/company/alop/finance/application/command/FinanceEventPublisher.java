package com.company.alop.finance.application.command;

import com.company.alop.finance.domain.event.DomainEvent;
import java.util.List;

@FunctionalInterface
public interface FinanceEventPublisher {

  void publish(List<DomainEvent> events);

  static FinanceEventPublisher noop() {
    return events -> {};
  }
}
