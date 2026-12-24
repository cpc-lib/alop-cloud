package com.company.alop.ownersettlement.domain.service;

import com.company.alop.ownersettlement.api.enums.SettlementLineCategory;
import com.company.alop.ownersettlement.api.enums.SettlementSourceType;
import com.company.alop.ownersettlement.domain.eligibility.EligibleSourceFact;
import com.company.alop.ownersettlement.domain.eligibility.SourceEligibilityGuard;
import com.company.alop.ownersettlement.domain.model.DateRange;
import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import com.company.alop.ownersettlement.domain.model.SourceReference;
import com.company.alop.ownersettlement.domain.owner.OwnerOperatingAgreement;
import com.company.alop.ownersettlement.domain.policy.SettlementCalculationPolicy;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementItem;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRule;
import com.company.alop.ownersettlement.domain.specification.SourceFactEligibilitySpecification;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * Domain service executing the priority-ordered calculation (INV-OS-5):
 * <ol>
 *   <li>Revenue allocation (applies active rule &amp; snapshots rule version into trace, INV-OS-2)</li>
 *   <li>Deductions (commission → property-management → maintenance → approved)</li>
 *   <li>Tax / withholding adjustment (applied last; positive &amp; negative lines net)</li>
 * </ol>
 */
public final class OwnerSettlementCalculator {

  private final SettlementCalculationPolicy calculationPolicy = new SettlementCalculationPolicy();
  private final SourceFactEligibilitySpecification eligibilitySpec = new SourceFactEligibilitySpecification();

  public List<OwnerSettlementItem> calculateItems(
      long batchId,
      DateRange period,
      List<EligibleSourceFact> facts,
      List<OwnerOperatingAgreement> agreements,
      List<SettlementRule> rules,
      SourceEligibilityGuard guard,
      LongSupplier itemIdGenerator) {
    List<EligibleSourceFact> orderedFacts = facts.stream()
        .sorted(Comparator.comparingInt((EligibleSourceFact f) -> f.category().priority())
            .thenComparing(EligibleSourceFact::businessDate)
            .thenComparing(f -> f.source().canonicalKey()))
        .toList();

    List<OwnerSettlementItem> items = new ArrayList<>();
    for (EligibleSourceFact fact : orderedFacts) {
      SourceFactEligibilitySpecification.CheckOutcome outcome =
          eligibilitySpec.evaluate(fact, period, agreements, rules, guard);
      if (!outcome.eligible()) {
        continue;
      }
      SettlementRule rule = outcome.matchedRule();
      guard.reserveOrThrow(fact.tenantId(), fact.ownerId(), fact.source());

      if (fact.category() == SettlementLineCategory.REVENUE) {
        SettlementCalculationPolicy.RevenueRuleOutcome rev =
            calculationPolicy.applyRevenueRule(fact.amount(), rule);
        MoneyAmount net = rev.ownerGrossShare().subtract(rev.commissionDeduction());
        String trace = "{\"category\":\"REVENUE\",\"source\":\"" + fact.source().canonicalKey()
            + "\",\"appliedRate\":" + rev.appliedRate().toPlainString()
            + ",\"businessDate\":\"" + fact.businessDate()
            + "\",\"ruleSnapshot\":" + rule.snapshotJson() + "}";
        items.add(new OwnerSettlementItem(
            itemIdGenerator.getAsLong(),
            fact.tenantId(),
            batchId,
            fact.source(),
            SettlementLineCategory.REVENUE,
            rev.ownerGrossShare(),
            rev.commissionDeduction(),
            net,
            trace));
      } else {
        // Deductions and tax adjustments: positive reduces payable; negative is owner-favorable.
        MoneyAmount deduction = fact.amount();
        MoneyAmount net = deduction.negate();
        String trace = "{\"category\":\"" + fact.category().name()
            + "\",\"source\":\"" + fact.source().canonicalKey()
            + "\",\"businessDate\":\"" + fact.businessDate()
            + "\",\"ruleSnapshot\":" + rule.snapshotJson() + "}";
        SettlementSourceType type = fact.source().sourceType();
        items.add(new OwnerSettlementItem(
            itemIdGenerator.getAsLong(),
            fact.tenantId(),
            batchId,
            SourceReference.of(type, fact.source().sourceId()),
            fact.category(),
            MoneyAmount.ZERO,
            deduction,
            net,
            trace));
      }
    }
    return items;
  }
}
