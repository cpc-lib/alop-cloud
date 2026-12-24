package com.company.alop.billing.infrastructure.integration;

import java.time.Instant;

/**
 * Persistent integration task tracking cross-domain handoff between Billing and Finance
 * without merging {@code Bill} and {@code Receivable}.
 */
public record FinanceReceivableIntegrationTask(
    long taskId,
    long tenantId,
    long billId,
    String eventType,
    String idempotencyKey,
    FinanceIntegrationStatus status,
    int retryCount,
    String lastError,
    Instant nextRetryAt) {

  public FinanceReceivableIntegrationTask {
    if (taskId <= 0 || tenantId <= 0 || billId <= 0
        || eventType == null || eventType.isBlank()
        || idempotencyKey == null || idempotencyKey.isBlank()
        || status == null || retryCount < 0) {
      throw new IllegalArgumentException("Invalid FinanceReceivableIntegrationTask");
    }
  }
}
