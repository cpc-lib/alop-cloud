package com.company.alop.integration.api.event;

import com.company.alop.integration.api.enums.ProviderStatus;
import java.time.Instant;

/** Event emitted when an external provider transitions lifecycle state. */
public record ProviderStatusChangedEvent(
        String eventId,
        long tenantId,
        long providerId,
        String providerCode,
        ProviderStatus previousStatus,
        ProviderStatus currentStatus,
        String reason,
        Instant occurredAt) implements IntegrationDomainEventContract {

    public static final String EVENT_TYPE = "ProviderStatusChanged";

    @Override
    public String eventType() {
        return EVENT_TYPE;
    }
}
