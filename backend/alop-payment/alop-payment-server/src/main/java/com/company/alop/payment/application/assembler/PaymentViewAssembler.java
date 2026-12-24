package com.company.alop.payment.application.assembler;

import com.company.alop.payment.api.dto.Money;
import com.company.alop.payment.api.dto.PaymentAttemptView;
import com.company.alop.payment.api.dto.PaymentBusinessTarget;
import com.company.alop.payment.api.dto.PaymentMerchantView;
import com.company.alop.payment.api.dto.PaymentOrderView;
import com.company.alop.payment.api.dto.PaymentTransactionView;
import com.company.alop.payment.api.dto.RefundOrderView;
import com.company.alop.payment.api.enums.PaymentAttemptStatus;
import com.company.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import com.company.alop.payment.domain.paymentattempt.PaymentAttempt;
import com.company.alop.payment.domain.paymentorder.PaymentBusinessRelation;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.paymenttransaction.PaymentTransaction;
import com.company.alop.payment.domain.refund.RefundOrder;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Maps payment domain aggregates and entities into published API DTO views.
 */
public final class PaymentViewAssembler {

  public Money toApiMoney(com.company.alop.payment.domain.model.Money domainMoney) {
    if (domainMoney == null) {
      return null;
    }
    return new Money(domainMoney.amount(), domainMoney.currency());
  }

  public PaymentOrderView toOrderView(
      PaymentOrder order,
      List<PaymentBusinessRelation> relations,
      String attemptNo,
      Map<String, Object> clientAction) {
    if (order == null) {
      throw new IllegalArgumentException("order is required");
    }
    PaymentAttempt active = order.activeAttempt();
    String processingState = (active != null && active.status() == PaymentAttemptStatus.UNKNOWN)
        ? "UNKNOWN"
        : order.status().name();
    com.company.alop.payment.domain.model.Money refundable = order.amount().subtract(order.refundedAmount());
    PaymentAttemptView attemptView = active == null
        ? null
        : toAttemptView(active, attemptNo != null ? attemptNo : active.providerRequestNo(), clientAction);
    List<PaymentBusinessTarget> targetViews = relations == null
        ? List.of()
        : relations.stream().map(this::toBusinessTarget).toList();
    return new PaymentOrderView(
        order.paymentNo(),
        order.customerId(),
        toApiMoney(order.amount()),
        order.status(),
        processingState,
        order.expireAt(),
        order.paidAt(),
        toApiMoney(refundable),
        attemptView,
        targetViews);
  }

  public PaymentAttemptView toAttemptView(
      PaymentAttempt attempt, String attemptNo, Map<String, Object> clientAction) {
    if (attempt == null) {
      return null;
    }
    return new PaymentAttemptView(
        attemptNo != null && !attemptNo.isBlank() ? attemptNo : attempt.providerRequestNo(),
        attempt.channel(),
        attempt.paymentMethod(),
        attempt.status(),
        attempt.expireAt(),
        clientAction == null ? Map.of() : Map.copyOf(clientAction));
  }

  public PaymentTransactionView toTransactionView(PaymentTransaction tx, String attemptNo) {
    if (tx == null) {
      return null;
    }
    return new PaymentTransactionView(
        tx.id(),
        attemptNo,
        tx.channel(),
        tx.channelTradeNo(),
        tx.status().name(),
        toApiMoney(tx.amount()),
        new Money(BigDecimal.ZERO.setScale(2), tx.amount().currency()),
        tx.occurredAt(),
        tx.statusSource());
  }

  public RefundOrderView toRefundView(
      RefundOrder refundOrder,
      String refundNo,
      String paymentNo,
      String providerRefundNo,
      Instant succeededAt) {
    if (refundOrder == null) {
      return null;
    }
    return new RefundOrderView(
        refundNo,
        paymentNo,
        toApiMoney(refundOrder.amount()),
        refundOrder.status(),
        refundOrder.refundReservationId(),
        providerRefundNo,
        refundOrder.unknownSince(),
        succeededAt);
  }

  public PaymentMerchantView toMerchantView(TenantPaymentMerchant merchant) {
    if (merchant == null) {
      return null;
    }
    return new PaymentMerchantView(
        merchant.id(),
        merchant.channel(),
        merchant.merchantMode(),
        merchant.maskedMerchantId(),
        merchant.identity().appId(),
        merchant.status(),
        merchant.effectiveFrom(),
        merchant.effectiveTo());
  }

  public PaymentBusinessTarget toBusinessTarget(PaymentBusinessRelation relation) {
    return new PaymentBusinessTarget(
        relation.businessType(),
        relation.businessId(),
        relation.expectedAmount().amount().toPlainString());
  }
}
