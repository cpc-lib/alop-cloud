package com.company.alop.ownersettlement.domain.eligibility;

import com.company.alop.ownersettlement.api.enums.SettlementLineCategory;
import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import com.company.alop.ownersettlement.domain.model.SourceReference;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Authoritative source business fact re-fetched from Finance/Billing/Operations at calculate time.
 * Events only trigger refresh; facts must be confirmed/allocated (never draft).
 */
public record EligibleSourceFact(
    long tenantId,
    long ownerId,
    long assetId,
    SourceReference source,
    SettlementLineCategory category,
    MoneyAmount amount,
    LocalDate businessDate,
    boolean confirmed) {

  public EligibleSourceFact {
    if (tenantId <= 0 || ownerId <= 0 || assetId <= 0) {
      throw new IllegalArgumentException("tenantId, ownerId, and assetId must be positive");
    }
    Objects.requireNonNull(source, "source must not be null");
    Objects.requireNonNull(category, "category must not be null");
    Objects.requireNonNull(amount, "amount must not be null");
    Objects.requireNonNull(businessDate, "businessDate must not be null");
  }
}
