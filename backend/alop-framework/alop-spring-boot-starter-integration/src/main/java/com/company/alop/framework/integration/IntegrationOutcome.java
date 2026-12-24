package com.company.alop.framework.integration;

import java.time.Instant;
import java.util.Objects;

/**
 * Result of invoking an external integration provider.
 * Callers must reconcile {@link Status#UNKNOWN} outcomes rather than blindly retrying.
 */
public record IntegrationOutcome(
        Status status,
        String externalReference,
        String errorCode,
        String errorMessage,
        Instant completedAt
) {

    public enum Status {
        SUCCEEDED,
        RETRYABLE_FAILED,
        NON_RETRYABLE_FAILED,
        UNKNOWN
    }

    public IntegrationOutcome {
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(completedAt, "completedAt must not be null");
        externalReference = externalReference == null ? "" : externalReference.trim();
        errorCode = errorCode == null ? "" : errorCode.trim();
        errorMessage = errorMessage == null ? "" : errorMessage.trim();
    }

    public boolean isUnknown() {
        return status == Status.UNKNOWN;
    }

    public static IntegrationOutcome succeeded(String externalReference, Instant completedAt) {
        return new IntegrationOutcome(Status.SUCCEEDED, externalReference, "", "", completedAt);
    }

    public static IntegrationOutcome retryableFailure(String errorCode, String errorMessage, Instant completedAt) {
        return new IntegrationOutcome(Status.RETRYABLE_FAILED, "", errorCode, errorMessage, completedAt);
    }

    public static IntegrationOutcome nonRetryableFailure(String errorCode, String errorMessage, Instant completedAt) {
        return new IntegrationOutcome(Status.NON_RETRYABLE_FAILED, "", errorCode, errorMessage, completedAt);
    }

    public static IntegrationOutcome unknown(String errorCode, String errorMessage, Instant completedAt) {
        return new IntegrationOutcome(Status.UNKNOWN, "", errorCode, errorMessage, completedAt);
    }
}
