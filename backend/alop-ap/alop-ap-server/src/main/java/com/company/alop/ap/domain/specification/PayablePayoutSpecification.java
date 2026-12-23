package com.company.alop.ap.domain.specification;

import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.payable.Payable;

/** Checks the exact-money guard before a payout is recorded. */
public final class PayablePayoutSpecification {
  public boolean isSatisfiedBy(Payable payable, Money amount) {
    return payable != null
        && amount != null
        && amount.isPositive()
        && payable.outstandingAmount().currency().equals(amount.currency())
        && payable.outstandingAmount().compareTo(amount) >= 0
        && !isTerminal(payable.status());
  }

  public void ensureSatisfiedBy(Payable payable, Money amount) {
    if (amount == null || !amount.isPositive()) {
      throw new ApDomainException("AP_PAYOUT_AMOUNT_INVALID", "payout amount must be positive");
    }
    if (payable == null || payable.outstandingAmount().currency().equals(amount.currency()) == false) {
      throw new ApDomainException("AP_CURRENCY_MISMATCH", "payout currency must match payable");
    }
    if (payable.outstandingAmount().compareTo(amount) < 0) {
      throw new ApDomainException("AP_PAYOUT_EXCEEDS_OUTSTANDING", "payout exceeds outstanding amount");
    }
    if (isTerminal(payable.status())) {
      throw new ApDomainException("AP_PAYABLE_TERMINAL", "terminal payable cannot be paid");
    }
  }

  private static boolean isTerminal(PayableStatus status) {
    return status == PayableStatus.PAID
        || status == PayableStatus.CANCELLED
        || status == PayableStatus.WRITTEN_OFF;
  }
}
