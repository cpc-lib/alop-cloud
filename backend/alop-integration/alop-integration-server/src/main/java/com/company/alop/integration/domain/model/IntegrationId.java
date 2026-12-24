package com.company.alop.integration.domain.model;

/** Typed positive identifier for integration domain aggregates. */
public record IntegrationId(long value) {

    public IntegrationId {
        if (value <= 0) {
            throw new IllegalArgumentException("IntegrationId must be positive: " + value);
        }
    }
}
