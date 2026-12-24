package com.company.alop.infra.api.enums;

/**
 * Lifecycle states for {@code IntegrationTask} as defined in
 * {@code spec/alop-v7.0/02-domain/platform-integration/STATE-MACHINE.md}.
 */
public enum IntegrationTaskStatus {
    OPEN,
    RETRYING,
    WAITING_MANUAL,
    RESOLVED,
    CANCELLED
}
