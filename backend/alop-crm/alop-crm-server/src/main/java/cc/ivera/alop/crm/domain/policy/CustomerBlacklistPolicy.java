package cc.ivera.alop.crm.domain.policy;

import cc.ivera.alop.crm.api.enums.CustomerStatus;
import cc.ivera.alop.crm.domain.customer.Customer;
import cc.ivera.alop.crm.domain.model.CrmErrors;
import cc.ivera.alop.framework.common.error.BusinessException;

/** Blacklisted customers require explicit override approval before new business actions. */
public final class CustomerBlacklistPolicy {

  private CustomerBlacklistPolicy() {}

  public static void assertNotBlacklisted(Customer customer, boolean overrideApproved) {
    if (customer != null && customer.status == CustomerStatus.BLACKLISTED && !overrideApproved) {
      throw new BusinessException(CrmErrors.CUSTOMER_BLACKLISTED);
    }
  }
}
