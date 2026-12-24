package com.company.alop.ownersettlement.domain.policy;

import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import com.company.alop.ownersettlement.domain.owner.OwnerOperatingAgreement;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRule;
import java.util.List;

/** Enforces non-overlapping intervals for active agreements and rules (INV-OS-6). */
public final class AgreementIntervalPolicy {

  public void assertNoAgreementOverlap(
      OwnerOperatingAgreement candidate, List<OwnerOperatingAgreement> existing) {
    for (OwnerOperatingAgreement other : existing) {
      if (other.id() != candidate.id() && candidate.conflictsWith(other)) {
        throw new OwnerSettlementDomainException(
            OwnerSettlementErrors.OS_AGREEMENT_INTERVAL_OVERLAP,
            false,
            "Operating agreement interval overlaps with existing agreement " + other.agreementNo());
      }
    }
  }

  public void assertNoRuleOverlap(SettlementRule candidate, List<SettlementRule> existing) {
    for (SettlementRule other : existing) {
      if (other.id() != candidate.id() && candidate.conflictsWith(other)) {
        throw new OwnerSettlementDomainException(
            OwnerSettlementErrors.OS_RULE_INTERVAL_OVERLAP,
            false,
            "Settlement rule interval overlaps with existing rule version " + other.versionNo());
      }
    }
  }
}
