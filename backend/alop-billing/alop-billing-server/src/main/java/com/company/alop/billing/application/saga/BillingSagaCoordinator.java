package com.company.alop.billing.application.saga;

import java.time.Instant;
import java.util.Objects;

/**
 * Coordinates idempotent state transitions for Billing cross-domain handoffs (e.g.
 * {@code BillIssued} -> Finance {@code Receivable}) without ever blindly retrying
 * {@link BillingSagaStep.Status#UNKNOWN} steps.
 */
public final class BillingSagaCoordinator {

  private final int maxAttempts;

  public BillingSagaCoordinator(int maxAttempts) {
    if (maxAttempts <= 0) {
      throw new IllegalArgumentException("maxAttempts must be positive");
    }
    this.maxAttempts = maxAttempts;
  }

  public BillingSagaStep markRunning(BillingSagaStep step, Instant now) {
    Objects.requireNonNull(step, "step must not be null");
    Objects.requireNonNull(now, "now must not be null");
    if (!step.canSafelyRetry()) {
      throw new IllegalStateException(
          "Saga step " + step.stepName() + " in status " + step.status() + " cannot be retried blindly");
    }
    return new BillingSagaStep(
        step.stepName(),
        step.idempotencyKey(),
        BillingSagaStep.Status.RUNNING,
        step.attemptCount() + 1,
        null,
        now);
  }

  public BillingSagaStep markSucceeded(BillingSagaStep step, Instant now) {
    Objects.requireNonNull(step, "step must not be null");
    Objects.requireNonNull(now, "now must not be null");
    return new BillingSagaStep(
        step.stepName(),
        step.idempotencyKey(),
        BillingSagaStep.Status.SUCCEEDED,
        step.attemptCount(),
        null,
        now);
  }

  public BillingSagaStep markUnknown(BillingSagaStep step, String error, Instant now) {
    Objects.requireNonNull(step, "step must not be null");
    Objects.requireNonNull(now, "now must not be null");
    return new BillingSagaStep(
        step.stepName(),
        step.idempotencyKey(),
        BillingSagaStep.Status.UNKNOWN,
        step.attemptCount(),
        error,
        now);
  }

  public BillingSagaStep markRetryableFailure(BillingSagaStep step, String error, Instant now) {
    Objects.requireNonNull(step, "step must not be null");
    Objects.requireNonNull(now, "now must not be null");
    BillingSagaStep.Status next = step.attemptCount() >= maxAttempts
        ? BillingSagaStep.Status.FAILED_TERMINAL
        : BillingSagaStep.Status.RETRY_WAIT;
    return new BillingSagaStep(
        step.stepName(),
        step.idempotencyKey(),
        next,
        step.attemptCount(),
        error,
        now);
  }

  public int maxAttempts() {
    return maxAttempts;
  }
}
