package com.company.alop.agreement.domain.specification;

import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.domain.agreement.Agreement;
import java.util.OptionalInt;

/** Evaluates D90/D60/D30/D15/D7/D1 agreement reminder stages. */
public final class ExpiringReminderSpecification
    implements DomainSpecification<ExpiringReminderSpecification.Candidate> {

  private static final int[] THRESHOLDS = {90, 60, 30, 15, 7, 1};

  public record Candidate(Agreement agreement, int remainingDays) {}

  @Override
  public boolean isSatisfiedBy(Candidate candidate) {
    return candidate != null && stageFor(candidate.remainingDays()).isPresent();
  }

  public OptionalInt stageFor(int remainingDays) {
    if (remainingDays < 0) return OptionalInt.empty();
    for (int threshold : THRESHOLDS) {
      if (remainingDays == threshold) return OptionalInt.of(threshold);
    }
    return OptionalInt.empty();
  }

  public boolean agreementEligible(Agreement agreement) {
    if (agreement == null) return false;
    AgreementStatus status = agreement.status();
    return status == AgreementStatus.EFFECTIVE || status == AgreementStatus.EXPIRING;
  }

  public String triggerKey(long agreementId, int stage) {
    return "AGR:" + agreementId + ":D" + stage;
  }
}
