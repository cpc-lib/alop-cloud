package com.company.alop.integration.api.enums;

/** IntegrationTask lifecycle states aligned with platform-integration/STATE-MACHINE.md. */
public enum IntegrationTaskStatus {
    OPEN,
    RETRYING,
    WAITING_MANUAL,
    RESOLVED,
    CANCELLED
}
