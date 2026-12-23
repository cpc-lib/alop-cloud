package com.company.alop.finance.domain.specification;

import com.company.alop.finance.api.enums.UnidentifiedCollectionStatus;
import com.company.alop.finance.domain.unidentifiedcollection.UnidentifiedCollection;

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
