package com.company.alop.framework.integration;

import java.time.Duration;
import java.util.Objects;

/**
 * Bounded exponential backoff policy that explicitly blocks blind retries
 * on {@link IntegrationOutcome.Status#UNKNOWN} outcomes.
 */
public record IntegrationRetryPolicy(
        int maxAttempts,
        Duration initialBackoff,
        double multiplier,
        Duration maxBackoff
) {

    public IntegrationRetryPolicy {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1");
        }
        Objects.requireNonNull(initialBackoff, "initialBackoff must not be null");
        Objects.requireNonNull(maxBackoff, "maxBackoff must not be null");
        if (initialBackoff.isZero() || initialBackoff.isNegative()) {
            throw new IllegalArgumentException("initialBackoff must be positive");
        }
        if (maxBackoff.compareTo(initialBackoff) < 0) {
            throw new IllegalArgumentException("maxBackoff must be >= initialBackoff");
        }
        if (multiplier < 1.0 || Double.isNaN(multiplier) || Double.isInfinite(multiplier)) {
            throw new IllegalArgumentException("multiplier must be finite and >= 1.0");
        }
    }

    public static IntegrationRetryPolicy standard() {
        return new IntegrationRetryPolicy(3, Duration.ofMillis(200), 2.0, Duration.ofSeconds(10));
    }

    /**
     * Returns {@code true} only for explicitly retryable failures with remaining attempts.
     * Blind retries on {@link IntegrationOutcome.Status#UNKNOWN} are always forbidden.
     */
    public boolean shouldRetry(IntegrationOutcome.Status status, int attempt) {
        Objects.requireNonNull(status, "status must not be null");
        if (attempt < 1 || attempt >= maxAttempts) {
            return false;
        }
        return status == IntegrationOutcome.Status.RETRYABLE_FAILED;
    }

    /**
     * Computes bounded exponential backoff delay for the given 1-based attempt number.
     */
    public Duration nextBackoff(int attempt) {
        if (attempt < 1) {
            throw new IllegalArgumentException("attempt must be at least 1");
        }
        double scaledMillis = initialBackoff.toMillis() * Math.pow(multiplier, attempt - 1);
        long maxMillis = maxBackoff.toMillis();
        if (scaledMillis >= maxMillis || Double.isInfinite(scaledMillis)) {
            return maxBackoff;
        }
        return Duration.ofMillis(Math.max(initialBackoff.toMillis(), Math.round(scaledMillis)));
    }
}
