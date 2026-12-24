package com.company.alop.asset.infrastructure.mq;

import java.time.Instant;
import java.util.Objects;

public record AssetEventEnvelope(
    String eventId,
    String eventType,
    String eventVersion,
    String aggregateType,
    String aggregateId,
    int aggregateVersion,
    long tenantId,
    String traceId,
    Instant occurredAt,
    String payloadJson) {

  public AssetEventEnvelope {
    if (eventId == null || eventId.isBlank()) throw new IllegalArgumentException("eventId must not be blank");
    if (eventType == null || eventType.isBlank()) throw new IllegalArgumentException("eventType must not be blank");
    if (eventVersion == null || eventVersion.isBlank()) throw new IllegalArgumentException("eventVersion must not be blank");
    if (aggregateType == null || aggregateType.isBlank()) throw new IllegalArgumentException("aggregateType must not be blank");
    if (aggregateId == null || aggregateId.isBlank()) throw new IllegalArgumentException("aggregateId must not be blank");
    if (tenantId <= 0) throw new IllegalArgumentException("tenantId must be positive");
    if (traceId == null || traceId.isBlank()) throw new IllegalArgumentException("traceId must not be blank");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    if (payloadJson == null || payloadJson.isBlank()) throw new IllegalArgumentException("payloadJson must not be blank");
  }
}
