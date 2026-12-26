package cc.ivera.alop.tax.application.command;

import cc.ivera.alop.tax.domain.event.TaxDomainEvent;

/**
 * Outbound port for publishing tax domain events to an outbox or message broker.
 */
@FunctionalInterface
public interface TaxEventPublisherPort {

  void publish(TaxDomainEvent event);
}
