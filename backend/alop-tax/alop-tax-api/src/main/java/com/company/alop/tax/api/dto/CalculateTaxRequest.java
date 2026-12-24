package com.company.alop.tax.api.dto;

import com.company.alop.tax.api.enums.AmountMode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

/**
 * Request contract for deterministic tax calculation.
 */
public record CalculateTaxRequest(
    long tenantId,
    String jurisdictionCode,
    String taxCategoryCode,
    Instant businessTime,
    BigDecimal amount,
    String currency,
    AmountMode amountMode) {

  public CalculateTaxRequest {
    if (tenantId < 0) {
      throw new IllegalArgumentException("tenantId must be non-negative");
    }
    if (jurisdictionCode == null || jurisdictionCode.isBlank()) {
      jurisdictionCode = "CN";
    } else {
      jurisdictionCode = jurisdictionCode.trim();
    }
    if (taxCategoryCode == null || taxCategoryCode.isBlank()) {
      throw new IllegalArgumentException("taxCategoryCode must not be blank");
    }
    taxCategoryCode = taxCategoryCode.trim();
    Objects.requireNonNull(businessTime, "businessTime must not be null");
    if (amount == null || amount.signum() <= 0) {
      throw new IllegalArgumentException("amount must be positive");
    }
    if (currency == null || currency.trim().length() != 3) {
      throw new IllegalArgumentException("currency must be a 3-letter ISO-4217 code");
    }
    currency = currency.trim().toUpperCase(Locale.ROOT);
    Objects.requireNonNull(amountMode, "amountMode must not be null");
  }
}
