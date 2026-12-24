package com.company.alop.invoice.domain.event;

import com.company.alop.invoice.api.event.InvoiceEventTypes;
import java.time.Instant;
import java.util.Objects;

/** Domain event raised when an invoice red-flush completes. */
public record InvoiceRedFlushedDomainEvent(
    String eventId,
    long tenantId,
    long originalInvoiceId,
    long redInvoiceId,
    String redInvoiceNo,
    String reason,
    Instant occurredAt) implements InvoiceDomainEvent {

  public InvoiceRedFlushedDomainEvent {
    Objects.requireNonNull(eventId, "eventId");
    Objects.requireNonNull(redInvoiceNo, "redInvoiceNo");
    Objects.requireNonNull(occurredAt, "occurredAt");
  }

  @Override
  public String eventType() {
    return InvoiceEventTypes.INVOICE_RED_FLUSHED;
  }
}
