package com.company.alop.ownersettlement.domain.eligibility;

import java.util.List;
import java.util.Objects;

/** Result of evaluating a batch of candidate source facts against eligibility specifications. */
public record EligibilityEvaluationResult(
    List<EligibleSourceFact> eligible,
    List<RejectedFact> rejected) {

  public EligibilityEvaluationResult {
    eligible = List.copyOf(Objects.requireNonNull(eligible, "eligible must not be null"));
    rejected = List.copyOf(Objects.requireNonNull(rejected, "rejected must not be null"));
  }

  public record RejectedFact(EligibleSourceFact fact, String reason) {
    public RejectedFact {
      Objects.requireNonNull(fact, "fact must not be null");
      Objects.requireNonNull(reason, "reason must not be null");
    }
  }
}
