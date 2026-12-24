package com.company.alop.integration.domain.event;

import com.company.alop.integration.api.enums.ProviderStatus;
import java.time.Instant;

/** Raised when an external provider transitions state. */
public record ProviderTransitionedEvent(
        String eventId,
        long tenantId,
        long providerId,
        String providerCode,
        ProviderStatus fromStatus,
        ProviderStatus toStatus,
        String reason,
        Instant occurredAt) implements DomainEvent {
}
