package com.company.alop.ap.domain.service;

import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.api.enums.PaymentRequestStatus;
import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import java.util.Objects;

/**
 * Pure domain service implementing DOMAIN-SPEC section 11 closure conditions.
 * UNKNOWN payouts never count as closed.
 */
public final class PayableClosureService {

  public boolean isPayableClosed(
      Payable payable, boolean hasUnknownPayout, boolean hasActiveReservation) {
    Objects.requireNonNull(payable, "payable must not be null");
    if (hasUnknownPayout || hasActiveReservation) {
      return false;
    }
    PayableStatus status = payable.status();
    if (status == PayableStatus.PAID) {
      return payable.outstandingAmount().isZero();
    }
    return status == PayableStatus.CANCELLED || status == PayableStatus.WRITTEN_OFF;
  }

  public boolean isPaymentRequestClosed(PaymentRequest request, boolean hasUnknownPayout) {
    Objects.requireNonNull(request, "request must not be null");
    if (hasUnknownPayout) {
      return false;
    }
    PaymentRequestStatus status = request.status();
    return status == PaymentRequestStatus.SUCCESS
        || status == PaymentRequestStatus.FAILED
        || status == PaymentRequestStatus.REJECTED
        || status == PaymentRequestStatus.CANCELLED;
  }
}
