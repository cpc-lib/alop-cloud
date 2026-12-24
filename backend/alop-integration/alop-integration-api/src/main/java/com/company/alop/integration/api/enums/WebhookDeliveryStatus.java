package com.company.alop.integration.api.enums;

/** Verification and delivery outcome for an inbound webhook event. */
public enum WebhookDeliveryStatus {
    PENDING,
    VERIFIED,
    REJECTED,
    FAILED,
    DEAD_LETTER
}
