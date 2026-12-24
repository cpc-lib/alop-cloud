package com.company.alop.tax.application.command;

import com.company.alop.tax.domain.event.TaxDomainEvent;

/**
 * Outbound port for publishing tax domain events to an outbox or message broker.
 */
@FunctionalInterface
public interface TaxEventPublisherPort {

  void publish(TaxDomainEvent event);
}
