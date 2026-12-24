package com.company.alop.ownersettlement.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Dry-run preview of eligible and rejected source facts for an owner period. */
public record EligibilityPreviewDto(
    long tenantId,
    long ownerId,
    LocalDate periodStart,
    LocalDate periodEnd,
    int eligibleCount,
    int rejectedCount,
    BigDecimal estimatedGrossAmount,
    List<CandidateSummary> candidates) {

  public record CandidateSummary(
      String sourceType,
      String sourceId,
      long assetId,
      LocalDate businessDate,
      BigDecimal amount,
      boolean eligible,
      String reason) {}
}
