package com.company.alop.integration.api.dto;

import com.company.alop.integration.api.enums.IntegrationHealthStatus;
import java.time.Instant;

/** Public DTO representing a point-in-time health check for an external provider. */
public record IntegrationHealthDto(
        long tenantId,
        String providerCode,
        IntegrationHealthStatus status,
        long latencyMs,
        String reason,
        Instant checkedAt) {
}
