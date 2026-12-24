package com.company.alop.tax.application.query;

import com.company.alop.tax.api.enums.AmountMode;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable query objects for tax rule lookup, resolution, and calculation.
 */
public final class TaxQueries {

  private TaxQueries() {
  }

  public record ListTaxRulesQuery(
      long actorTenantId,
      boolean platformAdmin,
      long targetTenantId,
      String taxCategoryCode,
      TaxRuleStatus status) {
    public ListTaxRulesQuery {
      if (actorTenantId < 0 || targetTenantId < 0) {
        throw new IllegalArgumentException("tenantIds must be non-negative");
      }
    }
  }

  public record GetTaxRuleQuery(
      long actorTenantId,
      boolean platformAdmin,
      long targetTenantId,
      long ruleId) {
    public GetTaxRuleQuery {
      if (actorTenantId < 0 || targetTenantId < 0 || ruleId <= 0) {
        throw new IllegalArgumentException("invalid get tax rule query identifiers");
      }
    }
  }

  public record ResolveTaxRuleQuery(
      long tenantId,
      String jurisdictionCode,
      String taxCategoryCode,
      Instant businessTime) {
    public ResolveTaxRuleQuery {
      if (tenantId < 0) {
        throw new IllegalArgumentException("tenantId must be non-negative");
      }
      if (jurisdictionCode == null || jurisdictionCode.isBlank()) {
        jurisdictionCode = "CN";
      }
      if (taxCategoryCode == null || taxCategoryCode.isBlank()) {
        throw new IllegalArgumentException("taxCategoryCode must not be blank");
      }
      Objects.requireNonNull(businessTime, "businessTime must not be null");
    }
  }

  public record CalculateTaxQuery(
      long tenantId,
      String jurisdictionCode,
      String taxCategoryCode,
      Instant businessTime,
      BigDecimal amount,
      String currency,
      AmountMode amountMode) {
    public CalculateTaxQuery {
      if (tenantId < 0) {
        throw new IllegalArgumentException("tenantId must be non-negative");
      }
      if (jurisdictionCode == null || jurisdictionCode.isBlank()) {
        jurisdictionCode = "CN";
      }
      if (taxCategoryCode == null || taxCategoryCode.isBlank()) {
        throw new IllegalArgumentException("taxCategoryCode must not be blank");
      }
      Objects.requireNonNull(businessTime, "businessTime must not be null");
      if (amount == null || amount.signum() <= 0) {
        throw new IllegalArgumentException("amount must be positive");
      }
      if (currency == null || currency.isBlank()) {
        throw new IllegalArgumentException("currency must not be blank");
      }
      Objects.requireNonNull(amountMode, "amountMode must not be null");
    }
  }

  public record ListTaxCategoriesQuery(long tenantId) {
    public ListTaxCategoriesQuery {
      if (tenantId < 0) {
        throw new IllegalArgumentException("tenantId must be non-negative");
      }
    }
  }
}
