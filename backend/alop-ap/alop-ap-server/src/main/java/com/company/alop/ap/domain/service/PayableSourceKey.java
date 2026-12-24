package com.company.alop.ap.domain.service;

import java.util.Locale;

/** Composite idempotency key enforcing INV-AP-4: {@code (tenantId, sourceType, sourceId)}. */
public record PayableSourceKey(long tenantId, String sourceType, long sourceId) {
  public PayableSourceKey {
    if (tenantId <= 0 || sourceId <= 0 || sourceType == null || sourceType.isBlank()) {
      throw new IllegalArgumentException("tenantId, sourceType, and sourceId are required");
    }
    sourceType = sourceType.trim().toUpperCase(Locale.ROOT);
  }
}
