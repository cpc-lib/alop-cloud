package com.company.alop.ownersettlement.domain.settlementrule;

import com.company.alop.ownersettlement.api.enums.SettlementRuleType;
import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Typed parameters for evaluating a {@link SettlementRule} without external JSON libraries in domain. */
public record SettlementRuleSpec(
    BigDecimal commissionRate,
    MoneyAmount fixedFee,
    MoneyAmount minimumGuarantee,
    MoneyAmount fixedOwnerRent,
    BigDecimal ownerShareRate,
    List<RuleTier> tiers) {

  public SettlementRuleSpec {
    tiers = tiers == null ? List.of() : List.copyOf(tiers);
  }

  public static SettlementRuleSpec fixedPercentage(BigDecimal commissionRate) {
    validateRate(commissionRate, "commissionRate");
    return new SettlementRuleSpec(commissionRate, null, null, null, null, List.of());
  }

  public static SettlementRuleSpec fixedManagementFee(MoneyAmount fixedFee) {
    Objects.requireNonNull(fixedFee, "fixedFee must not be null");
    return new SettlementRuleSpec(null, fixedFee, null, null, null, List.of());
  }

  public static SettlementRuleSpec tieredPercentage(List<RuleTier> tiers) {
    if (tiers == null || tiers.isEmpty()) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_INVALID_RULE_PARAMS, false, "TIERED_PERCENTAGE requires non-empty tiers");
    }
    return new SettlementRuleSpec(null, null, null, null, null, tiers);
  }

  public static SettlementRuleSpec minimumGuarantee(MoneyAmount minimumGuarantee, BigDecimal commissionRate) {
    Objects.requireNonNull(minimumGuarantee, "minimumGuarantee must not be null");
    if (commissionRate != null) {
      validateRate(commissionRate, "commissionRate");
    }
    return new SettlementRuleSpec(commissionRate, null, minimumGuarantee, null, null, List.of());
  }

  public static SettlementRuleSpec fixedOwnerRent(MoneyAmount fixedOwnerRent) {
    Objects.requireNonNull(fixedOwnerRent, "fixedOwnerRent must not be null");
    return new SettlementRuleSpec(null, null, null, fixedOwnerRent, null, List.of());
  }

  public static SettlementRuleSpec revenueShare(BigDecimal ownerShareRate) {
    validateRate(ownerShareRate, "ownerShareRate");
    return new SettlementRuleSpec(null, null, null, null, ownerShareRate, List.of());
  }

  public static SettlementRuleSpec expensePassThrough() {
    return new SettlementRuleSpec(null, null, null, null, null, List.of());
  }

  public void validateFor(SettlementRuleType ruleType) {
    switch (ruleType) {
      case FIXED_PERCENTAGE -> {
        if (commissionRate == null) {
          throw invalid("FIXED_PERCENTAGE requires commissionRate");
        }
        validateRate(commissionRate, "commissionRate");
      }
      case FIXED_MANAGEMENT_FEE -> {
        if (fixedFee == null || fixedFee.isNegative()) {
          throw invalid("FIXED_MANAGEMENT_FEE requires non-negative fixedFee");
        }
      }
      case TIERED_PERCENTAGE -> {
        if (tiers.isEmpty()) {
          throw invalid("TIERED_PERCENTAGE requires at least one tier");
        }
      }
      case MINIMUM_GUARANTEE -> {
        if (minimumGuarantee == null || minimumGuarantee.isNegative()) {
          throw invalid("MINIMUM_GUARANTEE requires non-negative minimumGuarantee");
        }
      }
      case FIXED_OWNER_RENT -> {
        if (fixedOwnerRent == null || fixedOwnerRent.isNegative()) {
          throw invalid("FIXED_OWNER_RENT requires non-negative fixedOwnerRent");
        }
      }
      case REVENUE_SHARE -> {
        if (ownerShareRate == null) {
          throw invalid("REVENUE_SHARE requires ownerShareRate");
        }
        validateRate(ownerShareRate, "ownerShareRate");
      }
      case EXPENSE_PASS_THROUGH -> { /* no mandatory numeric parameters */ }
    }
  }

  private static void validateRate(BigDecimal rate, String field) {
    if (rate == null || rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0) {
      throw invalid(field + " must be in [0, 1]");
    }
  }

  private static OwnerSettlementDomainException invalid(String msg) {
    return new OwnerSettlementDomainException(OwnerSettlementErrors.OS_INVALID_RULE_PARAMS, false, msg);
  }
}
