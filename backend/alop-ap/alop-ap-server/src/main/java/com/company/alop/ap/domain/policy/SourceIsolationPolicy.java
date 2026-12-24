package com.company.alop.ap.domain.policy;

import com.company.alop.ap.domain.model.ApDomainException;
import java.util.Locale;
import java.util.Set;

/**
 * Enforces INV-AP-1 (AR/AP separation): customer Receivables must never be reused as AP Payables.
 */
public final class SourceIsolationPolicy {
  private static final Set<String> FORBIDDEN_AR_SOURCES = Set.of(
      "RECEIVABLE",
      "CUSTOMER_RECEIVABLE",
      "CUSTOMER_AR",
      "AR_RECEIVABLE",
      "BILL_RECEIVABLE");

  public String validateAndNormalizeSourceType(String sourceType) {
    if (sourceType == null || sourceType.isBlank()) {
      throw new IllegalArgumentException("sourceType is required");
    }
    String normalized = sourceType.trim().toUpperCase(Locale.ROOT);
    if (FORBIDDEN_AR_SOURCES.contains(normalized)) {
      throw new ApDomainException(
          "AP_AR_SEPARATION_VIOLATION",
          "customer AR source type cannot be used as an AP payable: " + normalized);
    }
    return normalized;
  }
}
