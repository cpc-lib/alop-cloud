package com.company.alop.tax.interfaces.mq;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable MQ message wrapper carrying an explicit idempotency key for at-least-once delivery.
 */
public record TaxDomainEventMessage(
    String messageId,
    String routingKey,
    String eventType,
    long tenantId,
    String idempotencyKey,
    Instant publishedAt,
    String payloadJson) {

  public TaxDomainEventMessage {
    if (messageId == null || messageId.isBlank()
        || routingKey == null || routingKey.isBlank()
        || eventType == null || eventType.isBlank()
        || idempotencyKey == null || idempotencyKey.isBlank()
        || payloadJson == null || payloadJson.isBlank()) {
      throw new IllegalArgumentException("message fields must not be blank");
    }
    if (tenantId < 0) {
      throw new IllegalArgumentException("tenantId must be non-negative");
    }
    Objects.requireNonNull(publishedAt, "publishedAt must not be null");
  }
}
