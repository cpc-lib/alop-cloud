package com.company.alop.integration.domain.health;

import com.company.alop.integration.api.enums.IntegrationHealthStatus;
import java.time.Instant;
import java.util.Objects;

/** Immutable health snapshot for a registered external provider. */
public record ProviderHealthSnapshot(
        long tenantId,
        String providerCode,
        IntegrationHealthStatus status,
        long latencyMs,
        String reason,
        Instant checkedAt) {

    public ProviderHealthSnapshot {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        if (providerCode == null || providerCode.isBlank()) {
            throw new IllegalArgumentException("providerCode must not be blank");
        }
        Objects.requireNonNull(status, "status");
        if (latencyMs < 0) {
            throw new IllegalArgumentException("latencyMs must not be negative");
        }
        Objects.requireNonNull(checkedAt, "checkedAt");
    }
}
