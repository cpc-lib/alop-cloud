package com.company.alop.tax.api.dto;

import com.company.alop.tax.api.enums.TaxMode;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Immutable tax snapshot contract copied by Billing/Invoice at document issue time.
 * Reversals produce a new negated snapshot rather than mutating historical rows (INV-TAX-3/8).
 */
public record TaxSnapshotDto(
    long ruleId,
    int ruleVersionNo,
    String taxCategoryCode,
    TaxMode taxModeSnapshot,
    BigDecimal taxRateSnapshot,
    BigDecimal netAmount,
    BigDecimal taxAmount,
    BigDecimal grossAmount,
    String currency) {

  public TaxSnapshotDto {
    if (ruleId <= 0 || ruleVersionNo <= 0 || taxCategoryCode == null || taxCategoryCode.isBlank()) {
      throw new IllegalArgumentException("tax snapshot rule identity is invalid");
    }
    Objects.requireNonNull(taxModeSnapshot, "taxModeSnapshot must not be null");
    Objects.requireNonNull(taxRateSnapshot, "taxRateSnapshot must not be null");
    Objects.requireNonNull(netAmount, "netAmount must not be null");
    Objects.requireNonNull(taxAmount, "taxAmount must not be null");
    Objects.requireNonNull(grossAmount, "grossAmount must not be null");
    if (currency == null || currency.length() != 3) {
      throw new IllegalArgumentException("currency must be a 3-letter ISO-4217 code");
    }
  }

  public TaxSnapshotDto negateForReversal() {
    return new TaxSnapshotDto(
        ruleId,
        ruleVersionNo,
        taxCategoryCode,
        taxModeSnapshot,
        taxRateSnapshot,
        netAmount.negate(),
        taxAmount.negate(),
        grossAmount.negate(),
        currency);
  }
}
