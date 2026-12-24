package com.company.alop.infra.domain.policy;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Pure domain policy for bounded exponential retry backoff calculation
 * and manual escalation threshold checks.
 */
public final class RetryBackoffPolicy {

    private final Duration baseBackoff;
    private final Duration maxBackoff;

    public RetryBackoffPolicy(Duration baseBackoff, Duration maxBackoff) {
        this.baseBackoff = Objects.requireNonNull(baseBackoff, "baseBackoff must not be null");
        this.maxBackoff = Objects.requireNonNull(maxBackoff, "maxBackoff must not be null");
        if (baseBackoff.isNegative() || baseBackoff.isZero()) {
            throw new IllegalArgumentException("baseBackoff must be positive");
        }
        if (maxBackoff.compareTo(baseBackoff) < 0) {
            throw new IllegalArgumentException("maxBackoff must be >= baseBackoff");
        }
    }

    public static RetryBackoffPolicy defaultPolicy() {
        return new RetryBackoffPolicy(Duration.ofSeconds(30), Duration.ofMinutes(30));
    }

    /**
     * Computes delay = min(maxBackoff, baseBackoff * 2^(attempt - 1)).
     * Attempt is 1-based; values &lt;= 1 yield {@code baseBackoff}.
     */
    public Duration computeDelay(int attempt) {
        int exponent = Math.max(0, Math.min(attempt - 1, 30));
        long multiplier = 1L << exponent;
        long baseMillis = baseBackoff.toMillis();
        long maxMillis = maxBackoff.toMillis();
        long delayMillis;
        try {
            delayMillis = Math.multiplyExact(baseMillis, multiplier);
        } catch (ArithmeticException overflow) {
            delayMillis = maxMillis;
        }
        return Duration.ofMillis(Math.min(delayMillis, maxMillis));
    }

    public Instant nextRetryTime(Instant now, int attempt) {
        Objects.requireNonNull(now, "now must not be null");
        return now.plus(computeDelay(attempt));
    }

    public boolean shouldEscalateToManual(int retryCount, int maxRetries) {
        return retryCount >= maxRetries;
    }
}
