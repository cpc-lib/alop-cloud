package com.company.alop.framework.job;

import java.time.Instant;
import java.util.Objects;

/**
 * Outcome summary returned by a {@link ManagedJobHandler}.
 */
public record JobResult(
        Status status,
        int processedCount,
        int failedCount,
        String message,
        Instant finishedAt
) {

    public enum Status {
        SUCCEEDED,
        PARTIAL_FAILED,
        FAILED,
        SKIPPED_OVERLAP
    }

    public JobResult {
        Objects.requireNonNull(status, "status must not be null");
        if (processedCount < 0) {
            throw new IllegalArgumentException("processedCount must not be negative");
        }
        if (failedCount < 0) {
            throw new IllegalArgumentException("failedCount must not be negative");
        }
        message = message == null ? "" : message.trim();
        Objects.requireNonNull(finishedAt, "finishedAt must not be null");
    }

    public static JobResult succeeded(int processedCount, String message, Instant finishedAt) {
        return new JobResult(Status.SUCCEEDED, processedCount, 0, message, finishedAt);
    }

    public static JobResult failed(int processedCount, int failedCount, String message, Instant finishedAt) {
        return new JobResult(Status.FAILED, processedCount, failedCount, message, finishedAt);
    }

    public static JobResult skippedOverlap(String message, Instant finishedAt) {
        return new JobResult(Status.SKIPPED_OVERLAP, 0, 0, message, finishedAt);
    }
}
