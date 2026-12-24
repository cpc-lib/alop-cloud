package com.company.alop.tax.api.dto;

import com.company.alop.tax.api.enums.TaxMode;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Result contract returned by internal tax calculation.
 */
public record TaxCalculationResultDto(
    long ruleId,
    int ruleVersionNo,
    String jurisdictionCode,
    String taxCategoryCode,
    TaxMode taxModeSnapshot,
    BigDecimal taxRateSnapshot,
    BigDecimal netAmount,
    BigDecimal taxAmount,
    BigDecimal grossAmount,
    String currency) {

  public TaxCalculationResultDto {
    if (ruleId <= 0 || ruleVersionNo <= 0) {
      throw new IllegalArgumentException("ruleId and ruleVersionNo must be positive");
    }
    Objects.requireNonNull(jurisdictionCode, "jurisdictionCode must not be null");
    Objects.requireNonNull(taxCategoryCode, "taxCategoryCode must not be null");
    Objects.requireNonNull(taxModeSnapshot, "taxModeSnapshot must not be null");
    Objects.requireNonNull(taxRateSnapshot, "taxRateSnapshot must not be null");
    Objects.requireNonNull(netAmount, "netAmount must not be null");
    Objects.requireNonNull(taxAmount, "taxAmount must not be null");
    Objects.requireNonNull(grossAmount, "grossAmount must not be null");
    if (currency == null || currency.length() != 3) {
      throw new IllegalArgumentException("currency must be a 3-letter ISO-4217 code");
    }
  }
}
