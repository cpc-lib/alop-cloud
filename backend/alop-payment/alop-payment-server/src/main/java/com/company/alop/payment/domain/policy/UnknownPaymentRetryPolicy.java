package com.company.alop.payment.domain.policy;

import java.time.Duration;
import java.time.Instant;

/**
 * Pure exponential-backoff query schedule policy for {@code UNKNOWN} payment attempts and refund
 * orders (DOMAIN-SPEC section 15).
 *
 * <p>Never authorizes a blind create-payment or refund retry; it only computes the next provider
 * status query time or escalates to {@code WAITING_MANUAL} when the threshold is exceeded.
 */
public final class UnknownPaymentRetryPolicy {

  public static final int DEFAULT_MAX_QUERY_ATTEMPTS = 8;
  public static final Duration DEFAULT_INITIAL_DELAY = Duration.ofSeconds(15);
  public static final Duration DEFAULT_MAX_DELAY = Duration.ofMinutes(30);
  public static final Duration DEFAULT_ESCALATION_AGE = Duration.ofHours(2);

  private final int maxQueryAttempts;
  private final Duration initialDelay;
  private final Duration maxDelay;
  private final Duration escalationAge;

  public UnknownPaymentRetryPolicy() {
    this(DEFAULT_MAX_QUERY_ATTEMPTS, DEFAULT_INITIAL_DELAY, DEFAULT_MAX_DELAY, DEFAULT_ESCALATION_AGE);
  }

  public UnknownPaymentRetryPolicy(
      int maxQueryAttempts, Duration initialDelay, Duration maxDelay, Duration escalationAge) {
    if (maxQueryAttempts <= 0 || initialDelay == null || initialDelay.isZero()
        || initialDelay.isNegative() || maxDelay == null || maxDelay.compareTo(initialDelay) < 0
        || escalationAge == null || escalationAge.isNegative()) {
      throw new IllegalArgumentException("invalid unknown retry policy parameters");
    }
    this.maxQueryAttempts = maxQueryAttempts;
    this.initialDelay = initialDelay;
    this.maxDelay = maxDelay;
    this.escalationAge = escalationAge;
  }

  public record QuerySchedule(boolean queryProvider, boolean escalateManual, Instant nextQueryAt, String action) {}

  public QuerySchedule nextSchedule(Instant unknownSince, int completedQueries, Instant now) {
    if (unknownSince == null || now == null || completedQueries < 0) {
      throw new IllegalArgumentException("unknownSince, now and non-negative completedQueries are required");
    }
    Duration age = Duration.between(unknownSince, now);
    if (completedQueries >= maxQueryAttempts || (!age.isNegative() && age.compareTo(escalationAge) >= 0)) {
      return new QuerySchedule(false, true, null, "WAITING_MANUAL");
    }
    long multiplier = 1L << Math.min(completedQueries, 16);
    Duration delay = initialDelay.multipliedBy(multiplier);
    if (delay.compareTo(maxDelay) > 0) {
      delay = maxDelay;
    }
    return new QuerySchedule(true, false, now.plus(delay), "QUERY_PROVIDER");
  }
}
