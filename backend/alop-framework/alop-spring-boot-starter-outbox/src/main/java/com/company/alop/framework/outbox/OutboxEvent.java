package com.company.alop.framework.outbox;

/** A durable transactional Outbox row awaiting at-least-once publication. */
public record OutboxEvent(long id, long tenantId, String eventId, String aggregateType,
        String aggregateId, long aggregateVersion, String eventType, String eventVersion,
        String payloadJson) {
    public OutboxEvent {
        if (id <= 0) {
            throw new IllegalArgumentException("Outbox event ID must be positive");
        }
        if (tenantId <= 0) {
            throw new IllegalArgumentException("Outbox tenant ID must be positive");
        }
        requireText(eventId, "event ID", 64);
        requireText(aggregateType, "aggregate type", 64);
        requireText(aggregateId, "aggregate ID", 64);
        if (aggregateVersion < 0) {
            throw new IllegalArgumentException("Aggregate version must not be negative");
        }
        requireText(eventType, "event type", 128);
        requireText(eventVersion, "event version", 16);
        if (payloadJson == null || payloadJson.isBlank()) {
            throw new IllegalArgumentException("Outbox payload is required");
        }
    }

    private static void requireText(String value, String label, int maximum) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(label + " is invalid");
        }
    }
}
