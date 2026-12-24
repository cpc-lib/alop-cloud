package com.company.alop.integration.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity for inbound webhook endpoints. */
public record WebhookEndpointEntity(
        long id,
        long tenantId,
        String providerCode,
        String callbackPath,
        String signingSecretReference,
        boolean enabled,
        int version,
        LocalDateTime updatedAt) {
}
