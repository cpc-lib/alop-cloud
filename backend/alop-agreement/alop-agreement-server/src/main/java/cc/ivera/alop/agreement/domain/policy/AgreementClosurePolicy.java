package cc.ivera.alop.agreement.domain.policy;

import cc.ivera.alop.agreement.domain.agreement.Agreement;
import cc.ivera.alop.agreement.domain.model.AgreementClosureFacts;
import cc.ivera.alop.agreement.domain.model.AgreementErrors;
import cc.ivera.alop.agreement.domain.specification.AgreementClosableSpecification;
import cc.ivera.alop.framework.common.error.BusinessException;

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
