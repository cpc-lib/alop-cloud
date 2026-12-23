package com.company.alop.crm.domain.specification;

import com.company.alop.crm.domain.quotation.QuotationItem;

/** Selects quotation items priced below floor price. */
public class QuotationBelowFloorSpecification implements Specification<QuotationItem> {

  @Override
  public boolean isSatisfiedBy(QuotationItem candidate) {
    return candidate != null && candidate.floorPrice != null
        && candidate.unitPrice.compareTo(candidate.floorPrice) < 0;
  }
}
