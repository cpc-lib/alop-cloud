package com.company.alop.infra.api.dto;

import com.company.alop.infra.api.enums.HealthStatus;
import java.time.Instant;

/** Read model for infrastructure health probe results. */
public record HealthProbeDto(
        HealthStatus status,
        boolean dbReachable,
        long dbLatencyMs,
        long uptimeSeconds,
        Instant checkedAt) {
}
