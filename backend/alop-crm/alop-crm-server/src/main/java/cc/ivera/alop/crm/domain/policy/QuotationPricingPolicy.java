package cc.ivera.alop.crm.domain.policy;

import cc.ivera.alop.crm.domain.model.CrmErrors;
import cc.ivera.alop.crm.domain.quotation.QuotationItem;
import cc.ivera.alop.crm.domain.specification.QuotationBelowFloorSpecification;
import cc.ivera.alop.framework.common.error.BusinessException;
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
