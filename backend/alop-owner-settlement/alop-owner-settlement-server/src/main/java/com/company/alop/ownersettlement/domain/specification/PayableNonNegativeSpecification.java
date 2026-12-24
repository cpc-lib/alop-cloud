package com.company.alop.ownersettlement.domain.specification;

import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementErrors;

/** Enforces non-negative payable invariant (INV-OS-5 / {@code OS_PAYABLE_NEGATIVE}). */
public final class PayableNonNegativeSpecification {

  public boolean isSatisfiedBy(MoneyAmount payableAmount) {
    return payableAmount != null && !payableAmount.isNegative();
  }

  public void assertSatisfied(MoneyAmount payableAmount) {
    if (!isSatisfiedBy(payableAmount)) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_PAYABLE_NEGATIVE,
          false,
          "Payable amount must be >= 0, got " + payableAmount);
    }
  }
}
