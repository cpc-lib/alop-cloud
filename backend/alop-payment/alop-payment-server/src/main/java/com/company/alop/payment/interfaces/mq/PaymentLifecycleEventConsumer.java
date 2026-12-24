package com.company.alop.payment.interfaces.mq;

import com.company.alop.payment.api.enums.PaymentAttemptStatus;
import com.company.alop.payment.api.enums.PaymentOrderStatus;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.repository.PaymentOrderRepository;
import com.company.alop.payment.domain.service.PaymentDomainService;
import java.util.Objects;

/**
 * Consumes upstream lifecycle events specified in DOMAIN-SPEC section 30:
 * <ul>
 *   <li>{@code asset.reservation.expired.v1}</li>
 *   <li>{@code agreement.agreement.closed.v1}</li>
 * </ul>
 *
 * <p>If a linked payment order is unpaid and has no {@code UNKNOWN} attempt, it is closed. If the
 * order is already {@code SUCCESS}, funds are NEVER rolled back; it returns {@code ORPHAN_PAYMENT}
 * so Finance/Operations can handle refund or reallocation.
 */
public final class PaymentLifecycleEventConsumer {

  public static final String EVENT_RESERVATION_EXPIRED = "asset.reservation.expired.v1";
  public static final String EVENT_AGREEMENT_CLOSED = "agreement.agreement.closed.v1";

  public enum HandlingResult {
    CLOSED,
    ORPHAN_PAYMENT_MANUAL_REQUIRED,
    DEFERRED_UNKNOWN_ATTEMPT,
    IGNORED_NOT_FOUND
  }

  private final PaymentOrderRepository orderRepository;
  private final PaymentDomainService domainService;

  public PaymentLifecycleEventConsumer(
      PaymentOrderRepository orderRepository, PaymentDomainService domainService) {
    this.orderRepository = Objects.requireNonNull(orderRepository);
    this.domainService = Objects.requireNonNull(domainService);
  }

  public HandlingResult onReservationExpired(long tenantId, String paymentNo) {
    return closeOrFlagOrphan(tenantId, paymentNo, "RESERVATION_EXPIRED");
  }

  public HandlingResult onAgreementClosed(long tenantId, String paymentNo) {
    return closeOrFlagOrphan(tenantId, paymentNo, "AGREEMENT_CLOSED");
  }

  private HandlingResult closeOrFlagOrphan(long tenantId, String paymentNo, String reasonCode) {
    PaymentOrder order = orderRepository.findByTenantAndPaymentNo(tenantId, paymentNo).orElse(null);
    if (order == null) {
      return HandlingResult.IGNORED_NOT_FOUND;
    }
    if (order.status() == PaymentOrderStatus.SUCCESS
        || order.status() == PaymentOrderStatus.PARTIALLY_REFUNDED
        || order.status() == PaymentOrderStatus.REFUNDED) {
      return HandlingResult.ORPHAN_PAYMENT_MANUAL_REQUIRED;
    }
    if (order.activeAttempt() != null && order.activeAttempt().status() == PaymentAttemptStatus.UNKNOWN) {
      return HandlingResult.DEFERRED_UNKNOWN_ATTEMPT;
    }
    if (order.status() == PaymentOrderStatus.CLOSED) {
      return HandlingResult.CLOSED;
    }
    domainService.assertCloseAllowed(order, reasonCode);
    orderRepository.updateStatusWithVersion(order, 0);
    return HandlingResult.CLOSED;
  }
}
