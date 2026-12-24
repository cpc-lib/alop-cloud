package com.company.alop.invoice.api.event;

import java.time.Instant;

/**
 * Integration event requesting Notification Service to send an invoice email.
 * PDF/OFD binary bytes and pre-signed URLs must never enter RabbitMQ payloads.
 */
public record InvoiceDeliveryRequestedEvent(
    String eventId,
    long tenantId,
    long instructionId,
    long invoiceId,
    long applicationId,
    String source,
    String templateCode,
    Instant requestedAt) {}
