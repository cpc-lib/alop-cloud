package com.company.alop.invoice.api.event;

import java.math.BigDecimal;
import java.time.Instant;

/** Integration event published when a blue invoice is confirmed ISSUED. */
public record InvoiceIssuedEvent(
    String eventId,
    long tenantId,
    long invoiceId,
    long applicationId,
    String invoiceNo,
    String invoiceType,
    BigDecimal amount,
    BigDecimal taxAmount,
    Instant issuedAt) {}
