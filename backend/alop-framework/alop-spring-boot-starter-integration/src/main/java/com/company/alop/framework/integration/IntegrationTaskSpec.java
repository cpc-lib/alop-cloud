package com.company.alop.framework.integration;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable specification for an outbound integration call.
 */
public record IntegrationTaskSpec(
        long tenantId,
        String provider,
        String operation,
        String idempotencyKey,
        Map<String, String> headers,
        Duration timeout
) {

    public IntegrationTaskSpec {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        provider = requireNonBlank(provider, "provider");
        operation = requireNonBlank(operation, "operation");
        idempotencyKey = requireNonBlank(idempotencyKey, "idempotencyKey");
        headers = headers == null ? Map.of() : Map.copyOf(headers);
        Objects.requireNonNull(timeout, "timeout must not be null");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
