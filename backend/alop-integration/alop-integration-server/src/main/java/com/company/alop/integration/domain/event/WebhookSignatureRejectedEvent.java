package com.company.alop.integration.domain.event;

import java.time.Instant;

/** Raised when an inbound webhook signature check fails closed. */
public record WebhookSignatureRejectedEvent(
        String eventId,
        long tenantId,
        String providerCode,
        String callbackPath,
        String failureCode,
        Instant occurredAt) implements DomainEvent {
}
