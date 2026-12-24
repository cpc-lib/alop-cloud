package com.company.alop.ownersettlement.domain.specification;

import com.company.alop.ownersettlement.domain.eligibility.EligibleSourceFact;
import com.company.alop.ownersettlement.domain.eligibility.SourceEligibilityGuard;
import com.company.alop.ownersettlement.domain.model.DateRange;
import com.company.alop.ownersettlement.domain.owner.OwnerOperatingAgreement;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRule;
import java.util.List;
import java.util.Optional;

/**
 * Evaluates all eligibility rules from the V7.0 Domain Spec:
 * <ul>
 *   <li>fact is confirmed/allocated (not draft)</li>
 *   <li>businessDate falls within {@code [periodStart, periodEnd)} (INV-OS-8)</li>
 *   <li>businessDate falls within an ACTIVE agreement for {@code (owner, asset)} (INV-OS-6)</li>
 *   <li>not already consumed by any batch for that owner (INV-OS-1)</li>
 *   <li>an effective ACTIVE {@code SettlementRule} exists at businessDate</li>
 * </ul>
 */
public final class SourceFactEligibilitySpecification {

  public record CheckOutcome(
      boolean eligible,
      String reason,
      OwnerOperatingAgreement matchedAgreement,
      SettlementRule matchedRule) {}

  public CheckOutcome evaluate(
      EligibleSourceFact fact,
      DateRange batchPeriod,
      List<OwnerOperatingAgreement> agreements,
      List<SettlementRule> rules,
      SourceEligibilityGuard guard) {
    if (!fact.confirmed()) {
      return new CheckOutcome(false, "FACT_NOT_CONFIRMED", null, null);
    }
    if (!batchPeriod.contains(fact.businessDate())) {
      return new CheckOutcome(false, "OUTSIDE_BATCH_PERIOD", null, null);
    }
    if (guard.isConsumed(fact.tenantId(), fact.ownerId(), fact.source())) {
      return new CheckOutcome(false, "OS_SOURCE_ALREADY_CONSUMED", null, null);
    }
    Optional<OwnerOperatingAgreement> agreement = agreements.stream()
        .filter(a -> a.tenantId() == fact.tenantId()
            && a.ownerId() == fact.ownerId()
            && a.assetId() == fact.assetId()
            && a.isEffectiveOn(fact.businessDate()))
        .findFirst();
    if (agreement.isEmpty()) {
      return new CheckOutcome(false, "OS_AGREEMENT_NOT_EFFECTIVE", null, null);
    }
    long agreementId = agreement.get().id();
    Optional<SettlementRule> rule = rules.stream()
        .filter(r -> r.tenantId() == fact.tenantId()
            && r.ownerOperatingAgreementId() == agreementId
            && r.isEffectiveOn(fact.businessDate()))
        .findFirst();
    if (rule.isEmpty()) {
      return new CheckOutcome(false, "NO_EFFECTIVE_RULE", agreement.get(), null);
    }
    return new CheckOutcome(true, "ELIGIBLE", agreement.get(), rule.get());
  }
}
