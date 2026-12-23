package com.company.alop.tax.domain.taxsnapshot;

import com.company.alop.tax.api.enums.TaxMode;
import com.company.alop.tax.domain.service.TaxCalculation;
import com.company.alop.tax.domain.taxrule.TaxRule;
import java.math.BigDecimal;
import java.util.Objects;

public record TaxSnapshot(
    long ruleId,
    int ruleVersionNo,
    String taxCategoryCode,
    TaxMode taxModeSnapshot,
    BigDecimal taxRateSnapshot,
    BigDecimal netAmount,
    BigDecimal taxAmount,
    BigDecimal grossAmount,
    String currency) {

  public TaxSnapshot {
    if (ruleId <= 0 || ruleVersionNo <= 0 || taxCategoryCode == null || taxCategoryCode.isBlank()) {
      throw new IllegalArgumentException("tax snapshot rule identity is invalid");
    }
    Objects.requireNonNull(taxModeSnapshot, "taxModeSnapshot must not be null");
    Objects.requireNonNull(taxRateSnapshot, "taxRateSnapshot must not be null");
    Objects.requireNonNull(netAmount, "netAmount must not be null");
    Objects.requireNonNull(taxAmount, "taxAmount must not be null");
    Objects.requireNonNull(grossAmount, "grossAmount must not be null");
    if (currency == null || currency.length() != 3) {
      throw new IllegalArgumentException("currency must be a 3-letter code");
    }
  }

  public static TaxSnapshot from(TaxRule rule, TaxCalculation calculation) {
    Objects.requireNonNull(rule, "rule must not be null");
    Objects.requireNonNull(calculation, "calculation must not be null");
    return new TaxSnapshot(rule.id(), rule.versionNo(), rule.taxCategoryCode(), calculation.taxMode(),
        calculation.taxRate(), calculation.netAmount(), calculation.taxAmount(),
        calculation.grossAmount(), calculation.currency());
  }
}
