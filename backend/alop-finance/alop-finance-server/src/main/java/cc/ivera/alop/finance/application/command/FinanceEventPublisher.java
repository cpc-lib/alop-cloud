package cc.ivera.alop.finance.application.command;

import cc.ivera.alop.finance.domain.event.DomainEvent;
import java.util.List;

@FunctionalInterface
public interface FinanceEventPublisher {

  void publish(List<DomainEvent> events);

  static FinanceEventPublisher noop() {
    return events -> {};
  }
}
