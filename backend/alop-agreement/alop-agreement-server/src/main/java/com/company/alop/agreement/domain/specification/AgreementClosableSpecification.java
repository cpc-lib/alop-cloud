package com.company.alop.agreement.domain.specification;

import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.model.AgreementClosureFacts;

/** ADR-010: only EXPIRED/TERMINATED agreements with every closure gate satisfied are closable. */
public final class AgreementClosableSpecification
    implements DomainSpecification<AgreementClosableSpecification.Candidate> {

  public record Candidate(Agreement agreement, AgreementClosureFacts facts) {}

  @Override
  public boolean isSatisfiedBy(Candidate candidate) {
    if (candidate == null || candidate.agreement() == null || candidate.facts() == null) {
      return false;
    }
    AgreementStatus status = candidate.agreement().status();
    return (status == AgreementStatus.EXPIRED || status == AgreementStatus.TERMINATED)
        && candidate.facts().closable();
  }
}
