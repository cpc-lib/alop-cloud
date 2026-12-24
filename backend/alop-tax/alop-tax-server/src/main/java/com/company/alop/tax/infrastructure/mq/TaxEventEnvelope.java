package com.company.alop.tax.infrastructure.mq;

import java.time.Instant;
import java.util.Objects;

/**
 * Serialized outbound message envelope for tax domain events.
 */
public record TaxEventEnvelope(
    String eventId,
    String eventType,
    String routingKey,
    long tenantId,
    long aggregateId,
    Instant occurredAt,
    String payloadJson) {

  public TaxEventEnvelope {
    if (eventId == null || eventId.isBlank()
        || eventType == null || eventType.isBlank()
        || routingKey == null || routingKey.isBlank()
        || payloadJson == null || payloadJson.isBlank()) {
      throw new IllegalArgumentException("tax event envelope fields must not be blank");
    }
    if (tenantId < 0 || aggregateId <= 0) {
      throw new IllegalArgumentException("tax event envelope identifiers are invalid");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }
}
