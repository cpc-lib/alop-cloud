package cc.ivera.alop.agreement.application.handler;

import cc.ivera.alop.agreement.domain.event.DomainEvent;
import java.util.List;

/** Outbound event port; production adapter writes the Outbox in the local transaction. */
@FunctionalInterface
public interface AgreementEventPublisher {

  void publish(List<DomainEvent> events);

  static AgreementEventPublisher noop() {
    return events -> {};
  }
}
