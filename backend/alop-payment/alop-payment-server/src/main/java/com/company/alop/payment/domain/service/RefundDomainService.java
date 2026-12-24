package com.company.alop.payment.domain.service;

import com.company.alop.payment.api.enums.PaymentOrderStatus;
import com.company.alop.payment.api.enums.PaymentScene;
import com.company.alop.payment.api.enums.ProviderResultType;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.model.PaymentDomainException;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.policy.RefundApprovalPolicy;
import com.company.alop.payment.domain.refund.RefundOrder;
import com.company.alop.payment.domain.specification.RefundAmountSpecification;
import java.time.Instant;

/**
 * Pure domain service governing RefundOrder lifecycle, refundable balance guards, and
 * UNKNOWN reservation preservation (DOMAIN-SPEC sections 18-22).
 */
public final class RefundDomainService {

  private final RefundApprovalPolicy approvalPolicy;

  public RefundDomainService(RefundApprovalPolicy approvalPolicy) {
    this.approvalPolicy = approvalPolicy != null ? approvalPolicy : RefundApprovalPolicy.defaultCnyPolicy();
  }

  public void submitRefund(
      PaymentOrder paymentOrder,
      RefundOrder refundOrder,
      Money alreadySuccessOrReserved,
      String financeReservationId,
      PaymentScene scene) {
    if (paymentOrder == null || refundOrder == null) {
      throw new IllegalArgumentException("paymentOrder and refundOrder are required");
    }
    if (paymentOrder.tenantId() != refundOrder.tenantId() || paymentOrder.id() != refundOrder.paymentOrderId()) {
      throw new PaymentDomainException("REFUND_ORDER_MISMATCH", "refund does not belong to payment order");
    }
    if (paymentOrder.status() != PaymentOrderStatus.SUCCESS
        && paymentOrder.status() != PaymentOrderStatus.PARTIALLY_REFUNDED) {
      throw new PaymentDomainException("PAYMENT_ORDER_NOT_REFUNDABLE", "only paid orders may be refunded");
    }
    Money zero = new Money(java.math.BigDecimal.ZERO, paymentOrder.amount().currency());
    RefundAmountSpecification.requireWithinPaid(paymentOrder.amount(), alreadySuccessOrReserved, zero, refundOrder.amount());
    boolean requiresApproval = approvalPolicy.requiresApproval(scene, refundOrder.amount());
    refundOrder.submit(financeReservationId, requiresApproval);
  }

  /**
   * Applies the verified provider outcome to both {@link RefundOrder} and {@link PaymentOrder}.
   *
   * @return {@code true} if the Finance refund reservation must be kept (UNKNOWN), {@code false}
   *     if it must be confirmed (SUCCESS) or released (FAILED).
   */
  public boolean applyProviderOutcome(
      PaymentOrder paymentOrder, RefundOrder refundOrder, ProviderResultType resultType, Instant now) {
    if (paymentOrder == null || refundOrder == null || resultType == null || now == null) {
      throw new IllegalArgumentException("paymentOrder, refundOrder, resultType and now are required");
    }
    return switch (resultType) {
      case SUCCESS -> {
        refundOrder.providerSuccess();
        Money newTotal = paymentOrder.refundedAmount().add(refundOrder.amount());
        paymentOrder.applyRefundSuccess(newTotal);
        yield false;
      }
      case FAILED -> {
        refundOrder.providerFailed();
        yield false;
      }
      case UNKNOWN -> {
        refundOrder.providerUnknown(now);
        yield true;
      }
    };
  }
}
