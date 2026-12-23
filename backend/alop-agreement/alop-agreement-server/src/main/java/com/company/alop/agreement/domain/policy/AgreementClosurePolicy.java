package com.company.alop.agreement.domain.policy;

import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.model.AgreementClosureFacts;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.specification.AgreementClosableSpecification;
import com.company.alop.framework.common.error.BusinessException;

/** Evaluates / enforces ADR-010 closure gates. */
public final class AgreementClosurePolicy {

  private final AgreementClosableSpecification specification = new AgreementClosableSpecification();

  public boolean isClosable(Agreement agreement, AgreementClosureFacts facts) {
    return specification.isSatisfiedBy(new AgreementClosableSpecification.Candidate(agreement, facts));
  }

  public void ensureClosable(Agreement agreement, AgreementClosureFacts facts) {
    if (!isClosable(agreement, facts)) {
      throw new BusinessException(AgreementErrors.AGREEMENT_NOT_CLOSABLE);
    }
  }
}
