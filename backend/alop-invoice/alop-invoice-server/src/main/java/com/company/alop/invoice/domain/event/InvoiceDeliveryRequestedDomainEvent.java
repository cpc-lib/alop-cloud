package com.company.alop.invoice.domain.event;

import com.company.alop.invoice.api.event.InvoiceEventTypes;
import java.time.Instant;
import java.util.Objects;

/** Domain event requesting asynchronous email delivery without carrying PDF/OFD bytes. */
public record InvoiceDeliveryRequestedDomainEvent(
    String eventId,
    long tenantId,
    long instructionId,
    long invoiceId,
    long applicationId,
    String source,
    String templateCode,
    Instant occurredAt) implements InvoiceDomainEvent {

  public InvoiceDeliveryRequestedDomainEvent {
    Objects.requireNonNull(eventId, "eventId");
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(templateCode, "templateCode");
    Objects.requireNonNull(occurredAt, "occurredAt");
  }

  @Override
  public String eventType() {
    return InvoiceEventTypes.INVOICE_DELIVERY_REQUESTED;
  }
}
