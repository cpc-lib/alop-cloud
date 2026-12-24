package com.company.alop.ownersettlement.infrastructure.mq;

import java.time.Instant;
import java.util.Objects;

/** Outbox/MQ message envelope with explicit tenant and idempotency metadata. */
public record OwnerSettlementEventEnvelope(
    String eventId,
    String eventType,
    String routingKey,
    long tenantId,
    String idempotencyKey,
    Object payload,
    Instant occurredAt) {

  public OwnerSettlementEventEnvelope {
    Objects.requireNonNull(eventId, "eventId must not be null");
    Objects.requireNonNull(eventType, "eventType must not be null");
    Objects.requireNonNull(routingKey, "routingKey must not be null");
    Objects.requireNonNull(payload, "payload must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }
}
