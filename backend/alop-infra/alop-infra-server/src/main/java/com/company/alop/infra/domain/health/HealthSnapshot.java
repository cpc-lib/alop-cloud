package com.company.alop.infra.domain.health;

import com.company.alop.infra.api.enums.HealthStatus;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Immutable domain snapshot evaluating aggregated health status from component probes.
 */
public record HealthSnapshot(
        HealthStatus status,
        boolean dbReachable,
        long dbLatencyMs,
        long uptimeSeconds,
        Instant checkedAt,
        List<ComponentCheck> checks) {

    public record ComponentCheck(String name, boolean reachable, long latencyMs, String detail) {
        public ComponentCheck {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("component name must not be blank");
            }
            latencyMs = Math.max(0L, latencyMs);
        }
    }

    public HealthSnapshot {
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(checkedAt, "checkedAt must not be null");
        checks = checks == null ? List.of() : List.copyOf(checks);
        dbLatencyMs = Math.max(0L, dbLatencyMs);
        uptimeSeconds = Math.max(0L, uptimeSeconds);
    }

    public static HealthSnapshot evaluate(
            boolean dbReachable, long dbLatencyMs, long uptimeSeconds, Instant checkedAt, List<ComponentCheck> checks) {
        List<ComponentCheck> safeChecks = checks == null ? List.of() : List.copyOf(checks);
        HealthStatus status;
        if (!dbReachable) {
            status = HealthStatus.DOWN;
        } else if (safeChecks.stream().anyMatch(c -> !c.reachable())) {
            status = HealthStatus.DEGRADED;
        } else {
            status = HealthStatus.UP;
        }
        return new HealthSnapshot(status, dbReachable, dbLatencyMs, uptimeSeconds, checkedAt, safeChecks);
    }
}
