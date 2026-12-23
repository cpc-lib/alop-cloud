package com.company.alop.finance.domain.specification;

import com.company.alop.finance.domain.collection.CollectionRecord;
import com.company.alop.finance.domain.receivable.Receivable;
import java.math.BigDecimal;

public record AllocationSpecification(
    CollectionRecord collection, Receivable receivable, BigDecimal amount, String currency)
    implements Specification<Boolean> {

  @Override
  public boolean isSatisfiedBy(Boolean ignored) {
    if (collection == null || receivable == null || amount == null || amount.signum() <= 0) {
      return false;
    }
    if (collection.tenantId != receivable.tenantId || collection.customerId != receivable.customerId) {
      return false;
    }
    String requested = currency == null ? collection.currency : currency.trim().toUpperCase();
    return collection.currency.equals(requested)
        && amount.compareTo(collection.unallocatedAmount) <= 0
        && amount.compareTo(receivable.outstandingAmount) <= 0;
  }
}
