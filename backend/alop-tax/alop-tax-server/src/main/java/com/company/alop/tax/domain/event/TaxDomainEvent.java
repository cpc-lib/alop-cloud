package com.company.alop.tax.domain.event;

import java.time.Instant;

/**
 * Marker contract for immutable domain events emitted by the tax bounded context.
 */
public sealed interface TaxDomainEvent
    permits TaxRulePublishedDomainEvent, TaxRuleStatusChangedDomainEvent, TaxCategoryChangedDomainEvent {

  String eventId();

  String eventType();

  long tenantId();

  long aggregateId();

  Instant occurredAt();
}
