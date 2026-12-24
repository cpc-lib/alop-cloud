package com.company.alop.invoice.domain.event;

import com.company.alop.invoice.api.event.InvoiceEventTypes;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** Domain event raised when an invoice reaches ISSUED. */
public record InvoiceIssuedDomainEvent(
    String eventId,
    long tenantId,
    long invoiceId,
    long applicationId,
    String invoiceNo,
    String invoiceType,
    BigDecimal amount,
    BigDecimal taxAmount,
    Instant occurredAt) implements InvoiceDomainEvent {

  public InvoiceIssuedDomainEvent {
    Objects.requireNonNull(eventId, "eventId");
    Objects.requireNonNull(invoiceNo, "invoiceNo");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(occurredAt, "occurredAt");
  }

  @Override
  public String eventType() {
    return InvoiceEventTypes.INVOICE_ISSUED;
  }
}
