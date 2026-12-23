package com.company.alop.payment.domain.specification;

import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.model.PaymentDomainException;

public final class RefundAmountSpecification {
  private RefundAmountSpecification() {}

  public static void requireWithinPaid(Money paid, Money successfulRefunds, Money activeReservations, Money requested) {
    if (paid == null || successfulRefunds == null || activeReservations == null || requested == null) {
      throw new IllegalArgumentException("refund amounts are required");
    }
    paid.requireCurrency(successfulRefunds);
    paid.requireCurrency(activeReservations);
    paid.requireCurrency(requested);
    if (successfulRefunds.add(activeReservations).add(requested).amount().compareTo(paid.amount()) > 0) {
      throw new PaymentDomainException("REFUND_AMOUNT_EXCEEDED", "successful and reserved refunds exceed paid amount");
    }
  }
}
