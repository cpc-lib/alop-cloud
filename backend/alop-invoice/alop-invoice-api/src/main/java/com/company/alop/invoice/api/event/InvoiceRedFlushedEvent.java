package com.company.alop.invoice.api.event;

import java.time.Instant;

/** Integration event published when an invoice red-flush completes. */
public record InvoiceRedFlushedEvent(
    String eventId,
    long tenantId,
    long originalInvoiceId,
    long redInvoiceId,
    String redInvoiceNo,
    String reason,
    Instant redFlushedAt) {}
