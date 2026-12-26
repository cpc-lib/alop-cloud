package cc.ivera.alop.agreement.domain.specification;

import cc.ivera.alop.agreement.api.enums.AgreementStatus;
import cc.ivera.alop.agreement.domain.agreement.Agreement;

/** Only APPROVED -> WAITING_SIGNATURE agreements can accept a signature command. */
public final class AgreementSignableSpecification implements DomainSpecification<Agreement> {

  @Override
  public boolean isSatisfiedBy(Agreement agreement) {
    return agreement != null
        && agreement.status() == AgreementStatus.WAITING_SIGNATURE
        && agreement.signTime() == null;
  }
}
