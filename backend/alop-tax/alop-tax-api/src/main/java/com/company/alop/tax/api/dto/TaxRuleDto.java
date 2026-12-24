package com.company.alop.tax.api.dto;

import com.company.alop.tax.api.enums.TaxMode;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Published read contract for an effective-dated, versioned tax rule.
 */
public record TaxRuleDto(
    long id,
    long tenantId,
    String jurisdictionCode,
    String taxCategoryCode,
    TaxMode taxMode,
    BigDecimal taxRate,
    Instant effectiveFrom,
    Instant effectiveUntil,
    int versionNo,
    TaxRuleStatus status) {

  public TaxRuleDto {
    if (id <= 0 || tenantId < 0 || versionNo <= 0) {
      throw new IllegalArgumentException("tax rule identifiers are invalid");
    }
    Objects.requireNonNull(jurisdictionCode, "jurisdictionCode must not be null");
    Objects.requireNonNull(taxCategoryCode, "taxCategoryCode must not be null");
    Objects.requireNonNull(taxMode, "taxMode must not be null");
    Objects.requireNonNull(taxRate, "taxRate must not be null");
    Objects.requireNonNull(effectiveFrom, "effectiveFrom must not be null");
    Objects.requireNonNull(status, "status must not be null");
  }

  public boolean isPlatformScope() {
    return tenantId == 0L;
  }
}
