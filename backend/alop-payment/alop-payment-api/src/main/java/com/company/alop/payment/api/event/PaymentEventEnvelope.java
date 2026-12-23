package com.company.alop.payment.api.event;

import java.time.Instant;

public record PaymentEventEnvelope<T>(
    String eventId, String eventType, String eventVersion, String aggregateType,
    String aggregateId, long aggregateVersion, long tenantId, String traceId,
    String correlationId, Instant occurredAt, T data) {
  public PaymentEventEnvelope {
    if (eventId == null || eventId.isBlank() || eventType == null || data == null || tenantId <= 0) {
      throw new IllegalArgumentException("event identity, tenant and data are required");
    }
  }
}
