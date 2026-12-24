package com.company.alop.tax.application.command;

import com.company.alop.tax.api.enums.TaxMode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable command objects for tax category and tax rule lifecycle operations.
 */
public final class TaxCommands {

  private TaxCommands() {
  }

  public record CreateTaxCategoryCommand(
      long actorTenantId,
      boolean platformAdmin,
      String categoryCode,
      String categoryName) {
    public CreateTaxCategoryCommand {
      if (actorTenantId < 0) {
        throw new IllegalArgumentException("actorTenantId must be non-negative");
      }
      if (categoryCode == null || categoryCode.isBlank() || categoryName == null || categoryName.isBlank()) {
        throw new IllegalArgumentException("categoryCode and categoryName must not be blank");
      }
    }
  }

  public record DeactivateTaxCategoryCommand(
      long actorTenantId,
      boolean platformAdmin,
      long categoryId) {
    public DeactivateTaxCategoryCommand {
      if (actorTenantId < 0 || categoryId <= 0) {
        throw new IllegalArgumentException("actorTenantId must be non-negative and categoryId positive");
      }
    }
  }

  public record CreateTaxRuleCommand(
      long actorTenantId,
      boolean platformAdmin,
      long targetTenantId,
      String jurisdictionCode,
      String taxCategoryCode,
      TaxMode taxMode,
      BigDecimal taxRate,
      Instant effectiveFrom,
      Instant effectiveUntil) {
    public CreateTaxRuleCommand {
      if (actorTenantId < 0 || targetTenantId < 0) {
        throw new IllegalArgumentException("tenantIds must be non-negative");
      }
      Objects.requireNonNull(taxMode, "taxMode must not be null");
      Objects.requireNonNull(taxRate, "taxRate must not be null");
      Objects.requireNonNull(effectiveFrom, "effectiveFrom must not be null");
    }
  }

  public record PublishTaxRuleCommand(
      long actorTenantId,
      boolean platformAdmin,
      long targetTenantId,
      long ruleId,
      int expectedVersionNo,
      String reason) {
    public PublishTaxRuleCommand {
      if (actorTenantId < 0 || targetTenantId < 0 || ruleId <= 0 || expectedVersionNo <= 0) {
        throw new IllegalArgumentException("invalid publish tax rule command identifiers");
      }
    }
  }

  public record ChangeTaxRuleStatusCommand(
      long actorTenantId,
      boolean platformAdmin,
      long targetTenantId,
      long ruleId,
      int expectedVersionNo,
      String reason) {
    public ChangeTaxRuleStatusCommand {
      if (actorTenantId < 0 || targetTenantId < 0 || ruleId <= 0 || expectedVersionNo <= 0) {
        throw new IllegalArgumentException("invalid status change command identifiers");
      }
    }
  }
}
