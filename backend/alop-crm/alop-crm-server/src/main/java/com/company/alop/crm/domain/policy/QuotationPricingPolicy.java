package com.company.alop.crm.domain.policy;

import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.crm.domain.quotation.QuotationItem;
import com.company.alop.crm.domain.specification.QuotationBelowFloorSpecification;
import com.company.alop.framework.common.error.BusinessException;
import java.util.List;

/** Quotation below-floor prices require explicit special approval. */
public final class QuotationPricingPolicy {

  private QuotationPricingPolicy() {}

  public static void validate(List<QuotationItem> items, boolean specialApproval) {
    if (items == null) {
      return;
    }
    QuotationBelowFloorSpecification spec = new QuotationBelowFloorSpecification();
    for (QuotationItem item : items) {
      if (spec.isSatisfiedBy(item) && !specialApproval) {
        throw new BusinessException(CrmErrors.BELOW_FLOOR_PRICE);
      }
    }
  }
}
