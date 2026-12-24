package com.company.alop.integration.domain.webhook;

import com.company.alop.integration.api.enums.WebhookDeliveryStatus;
import java.time.Instant;
import java.util.Objects;

/** Immutable value object capturing a single inbound webhook verification attempt. */
public record WebhookDeliveryAttempt(
        String deliveryId,
        long tenantId,
        String providerCode,
        String callbackPath,
        WebhookDeliveryStatus status,
        String failureCode,
        Instant attemptedAt) {

    public WebhookDeliveryAttempt {
        if (deliveryId == null || deliveryId.isBlank()) {
            throw new IllegalArgumentException("deliveryId must not be blank");
        }
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        Objects.requireNonNull(providerCode, "providerCode");
        Objects.requireNonNull(callbackPath, "callbackPath");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(attemptedAt, "attemptedAt");
    }
}
