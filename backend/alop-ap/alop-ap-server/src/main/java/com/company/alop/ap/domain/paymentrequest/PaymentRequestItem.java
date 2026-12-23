package com.company.alop.ap.domain.paymentrequest;

import com.company.alop.ap.domain.model.Money;

/** Immutable payable allocation in a PaymentRequest. */
public record PaymentRequestItem(long payableId, Money amount) {
  public PaymentRequestItem {
    if (payableId <= 0 || amount == null || !amount.isPositive()) {
      throw new IllegalArgumentException("payableId and positive amount are required");
    }
  }
}
