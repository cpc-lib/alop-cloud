package com.company.alop.finance.domain.policy;

import com.company.alop.finance.domain.collection.CollectionRecord;
import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.finance.domain.receivable.Receivable;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;

public final class FinanceAllocationPolicy {

  private FinanceAllocationPolicy() {}

  public static void validateAllocation(
      CollectionRecord collection, Receivable receivable, BigDecimal amount, String currency) {
    if (collection == null || receivable == null) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    if (collection.tenantId != receivable.tenantId) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    if (collection.customerId != receivable.customerId) {
      throw new BusinessException(FinanceErrors.CUSTOMER_MISMATCH);
    }
    String requestedCurrency = currency == null ? collection.currency : currency.trim().toUpperCase();
    if (!collection.currency.equals(requestedCurrency)) {
      throw new BusinessException(FinanceErrors.CURRENCY_MISMATCH);
    }
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    if (amount.compareTo(collection.unallocatedAmount) > 0
        || amount.compareTo(receivable.outstandingAmount) > 0) {
      throw new BusinessException(FinanceErrors.ALLOCATION_EXCEEDS);
    }
  }
}
