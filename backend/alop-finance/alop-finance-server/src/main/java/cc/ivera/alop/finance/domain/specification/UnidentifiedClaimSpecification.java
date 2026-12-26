package cc.ivera.alop.finance.domain.specification;

import cc.ivera.alop.finance.api.enums.UnidentifiedCollectionStatus;
import cc.ivera.alop.finance.domain.unidentifiedcollection.UnidentifiedCollection;

public record UnidentifiedClaimSpecification(long customerId)
    implements Specification<UnidentifiedCollection> {

  @Override
  public boolean isSatisfiedBy(UnidentifiedCollection c) {
    if (c == null || customerId <= 0) {
      return false;
    }
    return c.status == UnidentifiedCollectionStatus.OPEN
        || c.status == UnidentifiedCollectionStatus.MATCH_CANDIDATE
        || c.status == UnidentifiedCollectionStatus.CLAIM_PENDING_APPROVAL;
  }
}
