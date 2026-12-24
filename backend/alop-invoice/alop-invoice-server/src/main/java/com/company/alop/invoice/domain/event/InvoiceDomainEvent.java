package com.company.alop.invoice.domain.event;

import java.time.Instant;

/** Marker interface for immutable domain events produced by the Invoice aggregate roots. */
public sealed interface InvoiceDomainEvent
    permits InvoiceIssuedDomainEvent, InvoiceRedFlushedDomainEvent, InvoiceDeliveryRequestedDomainEvent {

  String eventId();

  long tenantId();

  String eventType();

  Instant occurredAt();
}
