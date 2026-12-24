package com.company.alop.billing.infrastructure.integration;

import java.util.Objects;

/**
 * Safety guard ensuring {@code UNKNOWN} cross-domain integration tasks are never retried blindly.
 */
public final class IntegrationTaskGuard {

  private IntegrationTaskGuard() {}

  public static boolean isEligibleForRetry(FinanceReceivableIntegrationTask task) {
    Objects.requireNonNull(task, "task must not be null");
    return task.status() == FinanceIntegrationStatus.PENDING
        || task.status() == FinanceIntegrationStatus.RETRY_WAIT;
  }

  public static void requireRetrySafe(FinanceReceivableIntegrationTask task) {
    Objects.requireNonNull(task, "task must not be null");
    if (task.status() == FinanceIntegrationStatus.UNKNOWN) {
      throw new IllegalStateException(
          "Integration task " + task.taskId() + " is UNKNOWN and requires reconciliation before retry");
    }
    if (!isEligibleForRetry(task)) {
      throw new IllegalStateException(
          "Integration task " + task.taskId() + " in status " + task.status() + " is not retryable");
    }
  }
}
