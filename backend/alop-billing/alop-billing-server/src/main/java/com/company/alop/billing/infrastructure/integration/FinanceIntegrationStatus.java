package com.company.alop.billing.infrastructure.integration;

public enum FinanceIntegrationStatus {
  PENDING,
  SENT,
  COMPLETED,
  RETRY_WAIT,
  UNKNOWN,
  DEAD_LETTER
}
