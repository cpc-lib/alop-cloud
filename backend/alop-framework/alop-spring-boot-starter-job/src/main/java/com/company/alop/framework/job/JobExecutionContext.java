package com.company.alop.framework.job;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Tenant-aware execution context passed to scheduled or managed jobs.
 */
public record JobExecutionContext(
        String jobName,
        long tenantId,
        String traceId,
        String ownerId,
        Instant startedAt,
        Map<String, String> attributes
) {

    public JobExecutionContext {
        jobName = requireNonBlank(jobName, "jobName");
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        traceId = requireNonBlank(traceId, "traceId");
        ownerId = requireNonBlank(ownerId, "ownerId");
        Objects.requireNonNull(startedAt, "startedAt must not be null");
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }

    public String leaseKey() {
        return "job:" + jobName + ":t:" + tenantId;
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
