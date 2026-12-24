package com.company.alop.integration.infrastructure.mq;

import java.time.Instant;
import java.util.Objects;

/** Outbox/MQ envelope used for reliable integration event delivery. */
public record IntegrationEventEnvelope(
        String eventId,
        long tenantId,
        String eventType,
        String traceId,
        String payloadJson,
        Instant occurredAt) {

    public IntegrationEventEnvelope {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("eventType must not be blank");
        }
        Objects.requireNonNull(occurredAt, "occurredAt");
    }
}
