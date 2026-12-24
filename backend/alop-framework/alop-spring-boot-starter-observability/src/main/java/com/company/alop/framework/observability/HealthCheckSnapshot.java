package com.company.alop.framework.observability;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable snapshot of a service health check result.
 */
public record HealthCheckSnapshot(
        String serviceName,
        Status status,
        Instant checkedAt,
        Map<String, String> details
) {

    public enum Status {
        UP,
        DEGRADED,
        DOWN
    }

    public HealthCheckSnapshot {
        if (serviceName == null || serviceName.isBlank()) {
            throw new IllegalArgumentException("serviceName must not be blank");
        }
        serviceName = serviceName.trim();
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(checkedAt, "checkedAt must not be null");
        details = details == null ? Map.of() : Map.copyOf(details);
    }

    public static HealthCheckSnapshot up(String serviceName, Instant checkedAt, Map<String, String> details) {
        return new HealthCheckSnapshot(serviceName, Status.UP, checkedAt, details);
    }

    public static HealthCheckSnapshot degraded(String serviceName, Instant checkedAt, Map<String, String> details) {
        return new HealthCheckSnapshot(serviceName, Status.DEGRADED, checkedAt, details);
    }

    public static HealthCheckSnapshot down(String serviceName, Instant checkedAt, Map<String, String> details) {
        return new HealthCheckSnapshot(serviceName, Status.DOWN, checkedAt, details);
    }
}
