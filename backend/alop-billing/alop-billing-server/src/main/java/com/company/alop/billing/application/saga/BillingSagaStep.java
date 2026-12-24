package com.company.alop.billing.application.saga;

import java.time.Instant;

/**
 * Immutable snapshot of one step inside a Billing cross-domain saga.
 */
public record BillingSagaStep(
    String stepName,
    String idempotencyKey,
    Status status,
    int attemptCount,
    String lastError,
    Instant updatedAt) {

  public enum Status {
    PENDING,
    RUNNING,
    SUCCEEDED,
    RETRY_WAIT,
    UNKNOWN,
    FAILED_TERMINAL
  }

  public BillingSagaStep {
    if (stepName == null || stepName.isBlank()
        || idempotencyKey == null || idempotencyKey.isBlank()
        || status == null || attemptCount < 0 || updatedAt == null) {
      throw new IllegalArgumentException("Invalid BillingSagaStep");
    }
  }

  public boolean canSafelyRetry() {
    return status == Status.PENDING || status == Status.RETRY_WAIT;
  }
}
