package com.company.alop.tax.domain.specification;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tax.api.enums.TaxMode;
import com.company.alop.tax.domain.model.TaxErrors;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Validates tax rule creation invariants prior to aggregate instantiation.
 */
public final class TaxRuleParameterSpecification {

  private TaxRuleParameterSpecification() {
  }

  public static void validate(
      long tenantId,
      String jurisdictionCode,
      String taxCategoryCode,
      TaxMode taxMode,
      BigDecimal taxRate,
      Instant effectiveFrom,
      Instant effectiveUntil) {
    if (tenantId < 0
        || jurisdictionCode == null || jurisdictionCode.isBlank()
        || taxCategoryCode == null || taxCategoryCode.isBlank()
        || taxMode == null
        || taxRate == null || taxRate.signum() < 0
        || effectiveFrom == null
        || (effectiveUntil != null && !effectiveUntil.isAfter(effectiveFrom))) {
      throw new BusinessException(TaxErrors.INVALID_RULE);
    }
    if (taxMode == TaxMode.NON_TAXABLE && taxRate.signum() != 0) {
      throw new BusinessException(TaxErrors.INVALID_RULE);
    }
  }
}
