package com.company.alop.invoice.infrastructure.mq;

import com.company.alop.invoice.api.event.InvoiceDeliveryRequestedEvent;
import com.company.alop.invoice.api.event.InvoiceEventTypes;
import com.company.alop.invoice.api.event.InvoiceIssuedEvent;
import com.company.alop.invoice.api.event.InvoiceRedFlushedEvent;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Serializes invoice integration events into Outbox-ready payload maps.
 * Enforces the V6.4 rule that PDF/OFD bytes and pre-signed URLs never enter RabbitMQ.
 */
public final class InvoiceOutboxEventPublisher {

  public record OutboxEnvelope(String eventType, String eventId, long tenantId, Map<String, Object> payload) {}

  public OutboxEnvelope buildInvoiceIssued(InvoiceIssuedEvent event) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("invoiceId", event.invoiceId());
    payload.put("applicationId", event.applicationId());
    payload.put("invoiceNo", event.invoiceNo());
    payload.put("invoiceType", event.invoiceType());
    payload.put("amount", event.amount().toPlainString());
    payload.put("taxAmount", event.taxAmount() == null ? "0.00" : event.taxAmount().toPlainString());
    payload.put("issuedAt", event.issuedAt().toString());
    return new OutboxEnvelope(InvoiceEventTypes.INVOICE_ISSUED, event.eventId(), event.tenantId(), payload);
  }

  public OutboxEnvelope buildInvoiceRedFlushed(InvoiceRedFlushedEvent event) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("originalInvoiceId", event.originalInvoiceId());
    payload.put("redInvoiceId", event.redInvoiceId());
    payload.put("redInvoiceNo", event.redInvoiceNo());
    payload.put("reason", event.reason());
    payload.put("redFlushedAt", event.redFlushedAt().toString());
    return new OutboxEnvelope(InvoiceEventTypes.INVOICE_RED_FLUSHED, event.eventId(), event.tenantId(), payload);
  }

  public OutboxEnvelope buildDeliveryRequested(InvoiceDeliveryRequestedEvent event) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("instructionId", event.instructionId());
    payload.put("invoiceId", event.invoiceId());
    payload.put("applicationId", event.applicationId());
    payload.put("source", event.source());
    payload.put("templateCode", event.templateCode());
    payload.put("requestedAt", event.requestedAt().toString());
    return new OutboxEnvelope(InvoiceEventTypes.INVOICE_DELIVERY_REQUESTED, event.eventId(), event.tenantId(), payload);
  }
}
