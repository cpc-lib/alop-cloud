package com.company.alop.crm.application.command;

import com.company.alop.crm.domain.event.DomainEvent;
import java.util.List;

/** Application port for durable CRM event publication. */
@FunctionalInterface
public interface CrmEventPublisher {

  void publish(List<DomainEvent> events);

  static CrmEventPublisher noop() {
    return events -> {};
  }
}
