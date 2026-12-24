package com.company.alop.ap.domain.service;

import com.company.alop.ap.api.enums.PayoutStatus;
import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import com.company.alop.ap.domain.paymentrequest.PaymentRequestItem;
import com.company.alop.ap.domain.payout.PayoutOrder;
import com.company.alop.ap.domain.payouttransaction.PayoutTransaction;
import com.company.alop.ap.domain.policy.PayoutReservationPolicy;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure domain service coordinating payout exact-match validation, UNKNOWN safety,
 * and deterministic settlement ordering ({@code payableId ASC}).
 */
public final class PayoutExecutionDomainService {
  private final PayoutReservationPolicy reservationPolicy = new PayoutReservationPolicy();

  public void ensureExactAmountMatch(PaymentRequest request, Money payoutAmount) {
    Objects.requireNonNull(request, "request must not be null");
    Objects.requireNonNull(payoutAmount, "payoutAmount must not be null");
    if (request.requestedAmount().compareTo(payoutAmount) != 0) {
      throw new ApDomainException(
          "AP_AMOUNT_MISMATCH", "payout amount must exactly match requested amount");
    }
  }

  public void ensureChannelSwitchAllowed(PayoutOrder existingOrder, String nextChannel) {
    Objects.requireNonNull(existingOrder, "existingOrder must not be null");
    if (nextChannel == null || nextChannel.isBlank()) {
      throw new IllegalArgumentException("nextChannel is required");
    }
    if (!existingOrder.channel().equalsIgnoreCase(nextChannel.trim())
        && !reservationPolicy.canSwitchChannel(existingOrder.status())) {
      throw new ApDomainException(
          "AP_PAYOUT_CHANNEL_SWITCH_FORBIDDEN",
          "cannot switch payout channel while payout status is " + existingOrder.status());
    }
  }

  public PayoutTransaction applyConfirmedPayout(
      long transactionId,
      PaymentRequest request,
      PayoutOrder order,
      Map<Long, Payable> payablesById,
      String providerMerchantId,
      String channelTradeNo,
      Instant occurredAt) {
    Objects.requireNonNull(request, "request must not be null");
    Objects.requireNonNull(order, "order must not be null");
    Objects.requireNonNull(payablesById, "payablesById must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");

    ensureExactAmountMatch(request, order.amount());
    if (order.status() != PayoutStatus.SUCCESS) {
      throw new ApDomainException(
          "AP_PAYOUT_NOT_SUCCESS", "payout order must be SUCCESS before applying facts");
    }

    List<PaymentRequestItem> orderedItems = request.items().stream()
        .sorted(Comparator.comparingLong(PaymentRequestItem::payableId))
        .toList();
    for (PaymentRequestItem item : orderedItems) {
      Payable payable = payablesById.get(item.payableId());
      if (payable == null) {
        throw new ApDomainException(
            "AP_PAYABLE_NOT_FOUND", "missing payable " + item.payableId());
      }
      if (payable.tenantId() != request.tenantId()) {
        throw new ApDomainException(
            "AP_TENANT_ISOLATION_VIOLATION", "payable belongs to another tenant");
      }
      payable.recordPayout(item.amount());
    }

    return new PayoutTransaction(
        transactionId,
        request.tenantId(),
        order.payoutNo(),
        request.id(),
        order.channel(),
        providerMerchantId,
        channelTradeNo,
        order.amount(),
        order.lateSuccess(),
        occurredAt);
  }
}
