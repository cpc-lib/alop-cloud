package com.company.alop.integration.api.event;

import java.time.Instant;

/** Event emitted when an inbound webhook fails HMAC-SHA256 verification. */
public record WebhookVerificationFailedEvent(
        String eventId,
        long tenantId,
        String providerCode,
        String callbackPath,
        String failureCode,
        Instant occurredAt) implements IntegrationDomainEventContract {

    public static final String EVENT_TYPE = "WebhookVerificationFailed";

    @Override
    public String eventType() {
        return EVENT_TYPE;
    }
}
