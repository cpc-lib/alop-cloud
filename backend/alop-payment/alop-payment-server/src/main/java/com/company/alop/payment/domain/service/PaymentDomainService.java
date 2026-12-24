package com.company.alop.payment.domain.service;

import com.company.alop.payment.api.enums.PaymentAttemptStatus;
import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentMethod;
import com.company.alop.payment.api.enums.PaymentOrderStatus;
import com.company.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.model.PaymentDomainException;
import com.company.alop.payment.domain.model.PaymentIntentHash;
import com.company.alop.payment.domain.paymentattempt.PaymentAttempt;
import com.company.alop.payment.domain.paymentorder.PaymentBusinessRelation;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.specification.PaymentOrderSpecification;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Pure domain service enforcing cross-aggregate Payment invariants:
 * server-calculated intent hash dedup, merchant ownership, and UNKNOWN-safe attempt creation.
 */
public final class PaymentDomainService {

  public PaymentIntentHash calculateIntentHash(
      long tenantId, long customerId, String currency, List<PaymentBusinessRelation> relations) {
    if (relations == null || relations.isEmpty()) {
      throw new PaymentDomainException("PAYMENT_TARGET_REQUIRED", "at least one business target is required");
    }
    List<PaymentIntentHash.Target> targets = relations.stream()
        .map(r -> new PaymentIntentHash.Target(
            r.businessType().name(), r.businessId(), r.expectedAmount().amount()))
        .toList();
    return PaymentIntentHash.calculate(tenantId, customerId, currency, targets);
  }

  public void assertNoBlockingOrder(PaymentOrder existingOrder, Instant now) {
    if (existingOrder == null) {
      return;
    }
    if (existingOrder.status() == PaymentOrderStatus.SUCCESS
        || existingOrder.status() == PaymentOrderStatus.PARTIALLY_REFUNDED
        || existingOrder.status() == PaymentOrderStatus.REFUNDED) {
      throw new PaymentDomainException(
          "PAYMENT_BUSINESS_ALREADY_PAID_OR_PROCESSING",
          "business target is already paid; refresh balance from Finance");
    }
    boolean active = existingOrder.status() == PaymentOrderStatus.CREATED
        || existingOrder.status() == PaymentOrderStatus.PAYING;
    if (active && now.isBefore(existingOrder.expireAt())) {
      throw new PaymentDomainException(
          "PAYMENT_ACTIVE_ORDER_EXISTS",
          "an active payment order already exists for this intent");
    }
  }

  public Money sumExpectedAmount(List<PaymentBusinessRelation> relations, String currency) {
    if (relations == null || relations.isEmpty()) {
      throw new PaymentDomainException("PAYMENT_TARGET_REQUIRED", "at least one business target is required");
    }
    Money total = new Money(BigDecimal.ZERO, currency);
    for (PaymentBusinessRelation relation : relations) {
      total = total.add(relation.expectedAmount());
    }
    return total;
  }

  public PaymentAttempt startNewAttempt(
      PaymentOrder order,
      long attemptId,
      PaymentChannel channel,
      PaymentMethod paymentMethod,
      TenantPaymentMerchant merchant,
      String providerRequestNo,
      Instant attemptExpireAt,
      Instant now) {
    if (order == null || merchant == null) {
      throw new IllegalArgumentException("order and merchant are required");
    }
    merchant.requireTenant(order.tenantId());
    if (!merchant.effectiveAt(now)) {
      throw new PaymentDomainException("PAYMENT_MERCHANT_INACTIVE", "merchant config is not active");
    }
    if (merchant.channel() != channel) {
      throw new PaymentDomainException("PAYMENT_MERCHANT_CHANNEL_MISMATCH", "merchant channel does not match attempt");
    }
    PaymentOrderSpecification.requireAttemptCanBeCreated(order, order.activeAttempt());
    if (order.activeAttempt() != null && order.activeAttempt().status() == PaymentAttemptStatus.UNKNOWN) {
      throw new PaymentDomainException(
          "PAYMENT_UNKNOWN_ATTEMPT_BLOCKS_RETRY",
          "cannot switch channel while previous attempt is UNKNOWN");
    }
    PaymentAttempt attempt = PaymentAttempt.initiated(
        attemptId, order.tenantId(), order.paymentNo(), channel, paymentMethod,
        merchant.id(), merchant.credentialRef(), providerRequestNo, attemptExpireAt);
    order.startAttempt(attempt);
    return attempt;
  }

  public void assertCloseAllowed(PaymentOrder order, String reasonCode) {
    if (order == null) {
      throw new IllegalArgumentException("order is required");
    }
    if (order.activeAttempt() != null && order.activeAttempt().status() == PaymentAttemptStatus.UNKNOWN) {
      throw new PaymentDomainException(
          "PAYMENT_UNKNOWN_ATTEMPT_BLOCKS_CLOSE",
          "cannot close order while active attempt is UNKNOWN");
    }
    order.close(reasonCode);
  }
}
