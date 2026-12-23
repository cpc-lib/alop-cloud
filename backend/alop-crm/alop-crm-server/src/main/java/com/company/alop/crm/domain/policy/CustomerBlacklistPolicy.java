package com.company.alop.crm.domain.policy;

import com.company.alop.crm.api.enums.CustomerStatus;
import com.company.alop.crm.domain.customer.Customer;
import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.framework.common.error.BusinessException;

/** Blacklisted customers require explicit override approval before new business actions. */
public final class CustomerBlacklistPolicy {

  private CustomerBlacklistPolicy() {}

  public static void assertNotBlacklisted(Customer customer, boolean overrideApproved) {
    if (customer != null && customer.status == CustomerStatus.BLACKLISTED && !overrideApproved) {
      throw new BusinessException(CrmErrors.CUSTOMER_BLACKLISTED);
    }
  }
}
