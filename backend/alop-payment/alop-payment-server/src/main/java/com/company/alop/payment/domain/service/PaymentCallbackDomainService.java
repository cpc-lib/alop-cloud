package com.company.alop.payment.domain.service;

import com.company.alop.payment.api.enums.PaymentOrderStatus;
import com.company.alop.payment.domain.model.MerchantIdentity;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.model.PaymentDomainException;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.paymenttransaction.PaymentTransaction;
import com.company.alop.payment.domain.policy.LatePaymentSuccessPolicy;

/**
 * Pure domain service implementing the Callback Decision Matrix from {@code STATE-MACHINE.md}.
 */
public final class PaymentCallbackDomainService {

  private final LatePaymentSuccessPolicy lateSuccessPolicy = new LatePaymentSuccessPolicy();

  public enum Outcome {
    SUCCEEDED,
    LATE_SUCCEEDED,
    IDEMPOTENT_ACK
  }

  public record CallbackDecision(Outcome outcome, String reasonCode, String auditSeverity) {}

  public CallbackDecision decideAndApply(
      PaymentOrder order,
      MerchantIdentity expectedMerchant,
      MerchantIdentity actualMerchant,
      PaymentTransaction transaction,
      boolean signatureValid) {
    if (!signatureValid) {
      throw new PaymentDomainException("PAYMENT_SIGNATURE_INVALID", "callback signature verification failed");
    }
    if (order == null || transaction == null) {
      throw new IllegalArgumentException("order and transaction are required");
    }
    if (expectedMerchant != null && actualMerchant != null) {
      if (!expectedMerchant.merchantId().equals(actualMerchant.merchantId())
          || !java.util.Objects.equals(expectedMerchant.appId(), actualMerchant.appId())) {
        throw new PaymentDomainException("PAYMENT_MERCHANT_MISMATCH", "callback merchant identity does not match config");
      }
    }
    Money expectedAmount = order.amount();
    expectedAmount.requireExact(transaction.amount());
    transaction.requireOrder(order.tenantId(), order.id());

    if (order.status() == PaymentOrderStatus.SUCCESS
        || order.status() == PaymentOrderStatus.PARTIALLY_REFUNDED
        || order.status() == PaymentOrderStatus.REFUNDED) {
      PaymentTransaction paid = order.paidTransaction();
      if (paid != null && !paid.channelTradeNo().equals(transaction.channelTradeNo())) {
        throw new PaymentDomainException(
            "PAYMENT_DUPLICATE_TRADE_CONFLICT",
            "order already paid by a different provider tradeNo");
      }
      return new CallbackDecision(Outcome.IDEMPOTENT_ACK, "DUPLICATE_CALLBACK", "INFO");
    }

    if (order.status() == PaymentOrderStatus.CLOSED) {
      LatePaymentSuccessPolicy.Decision lateDecision = lateSuccessPolicy.evaluate(order, transaction);
      if (!lateDecision.accepted()) {
        throw new PaymentDomainException("PAYMENT_ORDER_INVALID_STATE", "late success rejected");
      }
      order.recordLateSuccess(transaction);
      return new CallbackDecision(Outcome.LATE_SUCCEEDED, lateDecision.reasonCode(), lateDecision.auditSeverity());
    }

    order.succeed(transaction, false);
    return new CallbackDecision(Outcome.SUCCEEDED, "PROVIDER_CALLBACK_SUCCESS", "INFO");
  }
}
