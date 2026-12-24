package com.company.alop.ap.domain.policy;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Exponential backoff and manual-escalation policy for {@code PayoutUnknownQueryJob}.
 */
public final class PayoutRetryBackoffPolicy {
  private final int maxQueryAttempts;
  private final Duration initialDelay;
  private final Duration maxDelay;

  public PayoutRetryBackoffPolicy() {
    this(10, Duration.ofSeconds(30), Duration.ofMinutes(30));
  }

  public PayoutRetryBackoffPolicy(int maxQueryAttempts, Duration initialDelay, Duration maxDelay) {
    if (maxQueryAttempts <= 0) {
      throw new IllegalArgumentException("maxQueryAttempts must be positive");
    }
    this.maxQueryAttempts = maxQueryAttempts;
    this.initialDelay = Objects.requireNonNull(initialDelay, "initialDelay must not be null");
    this.maxDelay = Objects.requireNonNull(maxDelay, "maxDelay must not be null");
    if (initialDelay.isZero() || initialDelay.isNegative() || maxDelay.compareTo(initialDelay) < 0) {
      throw new IllegalArgumentException("invalid backoff duration bounds");
    }
  }

  public boolean shouldEscalateToManual(int queryCount) {
    return queryCount >= maxQueryAttempts;
  }

  public Duration nextDelay(int queryCount) {
    if (queryCount <= 1) {
      return initialDelay;
    }
    int shift = Math.min(queryCount - 1, 16);
    long seconds = initialDelay.getSeconds();
    long maxSeconds = maxDelay.getSeconds();
    long scaled = seconds;
    for (int i = 0; i < shift; i++) {
      if (scaled >= maxSeconds / 2) {
        return maxDelay;
      }
      scaled *= 2;
    }
    Duration candidate = Duration.ofSeconds(scaled);
    return candidate.compareTo(maxDelay) > 0 ? maxDelay : candidate;
  }

  public Instant nextQueryAt(Instant now, int queryCount) {
    Objects.requireNonNull(now, "now must not be null");
    return now.plus(nextDelay(queryCount));
  }

  public int maxQueryAttempts() {
    return maxQueryAttempts;
  }
}
