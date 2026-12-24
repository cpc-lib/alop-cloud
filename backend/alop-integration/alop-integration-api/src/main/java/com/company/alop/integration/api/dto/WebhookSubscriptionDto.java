package com.company.alop.integration.api.dto;

import java.time.Instant;

/** Public DTO describing a webhook endpoint registration. */
public record WebhookSubscriptionDto(
        long id,
        long tenantId,
        String providerCode,
        String callbackPath,
        String signingSecretReference,
        boolean enabled,
        int version,
        Instant updatedAt) {
}
