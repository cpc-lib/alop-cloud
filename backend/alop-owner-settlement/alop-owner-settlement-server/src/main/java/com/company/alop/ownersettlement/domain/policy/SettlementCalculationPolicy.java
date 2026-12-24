package com.company.alop.ownersettlement.domain.policy;

import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import com.company.alop.ownersettlement.domain.settlementrule.RuleTier;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRule;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRuleSpec;
import java.math.BigDecimal;

/**
 * Evaluates owner gross revenue share and management commission across all 7 {@code SettlementRuleType}s.
 */
public final class SettlementCalculationPolicy {

  public record RevenueRuleOutcome(MoneyAmount ownerGrossShare, MoneyAmount commissionDeduction, BigDecimal appliedRate) {}

  public RevenueRuleOutcome applyRevenueRule(MoneyAmount sourceRevenue, SettlementRule rule) {
    SettlementRuleSpec spec = rule.spec();
    return switch (rule.ruleType()) {
      case FIXED_PERCENTAGE -> {
        MoneyAmount commission = sourceRevenue.multiplyRate(spec.commissionRate());
        yield new RevenueRuleOutcome(sourceRevenue, commission, spec.commissionRate());
      }
      case FIXED_MANAGEMENT_FEE ->
          new RevenueRuleOutcome(sourceRevenue, spec.fixedFee(), BigDecimal.ZERO);
      case TIERED_PERCENTAGE -> {
        RuleTier tier = resolveTier(sourceRevenue.value(), spec);
        MoneyAmount commission = sourceRevenue.multiplyRate(tier.commissionRate());
        yield new RevenueRuleOutcome(sourceRevenue, commission, tier.commissionRate());
      }
      case MINIMUM_GUARANTEE -> {
        MoneyAmount commission = spec.commissionRate() == null
            ? MoneyAmount.ZERO : sourceRevenue.multiplyRate(spec.commissionRate());
        MoneyAmount net = sourceRevenue.subtract(commission);
        if (net.compareTo(spec.minimumGuarantee()) < 0) {
          MoneyAmount guaranteedGross = spec.minimumGuarantee().add(commission);
          yield new RevenueRuleOutcome(guaranteedGross, commission,
              spec.commissionRate() == null ? BigDecimal.ZERO : spec.commissionRate());
        }
        yield new RevenueRuleOutcome(sourceRevenue, commission,
            spec.commissionRate() == null ? BigDecimal.ZERO : spec.commissionRate());
      }
      case FIXED_OWNER_RENT ->
          new RevenueRuleOutcome(spec.fixedOwnerRent(), MoneyAmount.ZERO, BigDecimal.ZERO);
      case REVENUE_SHARE -> {
        MoneyAmount ownerShare = sourceRevenue.multiplyRate(spec.ownerShareRate());
        yield new RevenueRuleOutcome(ownerShare, MoneyAmount.ZERO, spec.ownerShareRate());
      }
      case EXPENSE_PASS_THROUGH ->
          new RevenueRuleOutcome(sourceRevenue, MoneyAmount.ZERO, BigDecimal.ZERO);
    };
  }

  private static RuleTier resolveTier(BigDecimal gross, SettlementRuleSpec spec) {
    for (RuleTier tier : spec.tiers()) {
      if (tier.covers(gross)) {
        return tier;
      }
    }
    return spec.tiers().get(spec.tiers().size() - 1);
  }
}
