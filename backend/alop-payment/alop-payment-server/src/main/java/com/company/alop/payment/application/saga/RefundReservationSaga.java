package com.company.alop.payment.application.saga;

import com.company.alop.payment.api.enums.PaymentScene;
import com.company.alop.payment.api.enums.ProviderResultType;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.refund.RefundOrder;
import com.company.alop.payment.domain.service.RefundDomainService;
import java.time.Instant;
import java.util.Objects;

/**
 * Coordinates the Refund Financial Reservation saga between {@code alop-payment} and Finance.
 *
 * <p>Enforces DOMAIN-SPEC sections 19 and 21:
 * <ul>
 *   <li>Before submission, Finance must reserve the refundable amount.</li>
 *   <li>{@code SUCCESS} confirms the Finance reservation.</li>
 *   <li>{@code FAILED} / {@code CANCELLED} releases the Finance reservation idempotently.</li>
 *   <li>{@code UNKNOWN} MUST keep the Finance reservation — never release or blind-retry.</li>
 * </ul>
 */
public final class RefundReservationSaga {

  private final FinanceRefundReservationPort financePort;
  private final RefundDomainService refundDomainService;

  public RefundReservationSaga(
      FinanceRefundReservationPort financePort, RefundDomainService refundDomainService) {
    this.financePort = Objects.requireNonNull(financePort, "financePort must not be null");
    this.refundDomainService = Objects.requireNonNull(refundDomainService, "refundDomainService must not be null");
  }

  public record OutcomeResult(boolean reservationKept, boolean reservationConfirmed, boolean reservationReleased) {}

  public String reserveAndSubmit(
      PaymentOrder paymentOrder,
      RefundOrder refundOrder,
      Money alreadySuccessOrReserved,
      String refundRequestId,
      PaymentScene scene) {
    String reservationId = financePort.reserveRefundAmount(
        paymentOrder.tenantId(), paymentOrder.id(), refundOrder.amount(), refundRequestId);
    try {
      refundDomainService.submitRefund(paymentOrder, refundOrder, alreadySuccessOrReserved, reservationId, scene);
      return reservationId;
    } catch (RuntimeException ex) {
      financePort.releaseRefundReservation(paymentOrder.tenantId(), reservationId, "SUBMIT_REJECTED");
      throw ex;
    }
  }

  public OutcomeResult handleProviderOutcome(
      PaymentOrder paymentOrder,
      RefundOrder refundOrder,
      String refundNo,
      ProviderResultType resultType,
      Instant now) {
    boolean keepReservation = refundDomainService.applyProviderOutcome(paymentOrder, refundOrder, resultType, now);
    if (keepReservation) {
      return new OutcomeResult(true, false, false);
    }
    String reservationId = refundOrder.refundReservationId();
    if (resultType == ProviderResultType.SUCCESS) {
      if (reservationId != null && !reservationId.isBlank()) {
        financePort.confirmRefundReservation(paymentOrder.tenantId(), reservationId, refundNo);
      }
      return new OutcomeResult(false, true, false);
    }
    if (resultType == ProviderResultType.FAILED) {
      if (reservationId != null && !reservationId.isBlank()) {
        financePort.releaseRefundReservation(paymentOrder.tenantId(), reservationId, "PROVIDER_FAILED");
      }
      return new OutcomeResult(false, false, true);
    }
    return new OutcomeResult(true, false, false);
  }

  public void cancelRefund(RefundOrder refundOrder, String reason) {
    Objects.requireNonNull(refundOrder, "refundOrder must not be null");
    refundOrder.cancel();
    String reservationId = refundOrder.refundReservationId();
    if (reservationId != null && !reservationId.isBlank()) {
      financePort.releaseRefundReservation(refundOrder.tenantId(), reservationId, reason == null ? "CANCELLED" : reason);
    }
  }
}
