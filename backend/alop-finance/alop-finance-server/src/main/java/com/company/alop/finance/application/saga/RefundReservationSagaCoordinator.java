package com.company.alop.finance.application.saga;

import com.company.alop.finance.api.enums.RefundReservationStatus;
import com.company.alop.finance.domain.refundreservation.RefundAmountReservation;
import com.company.alop.finance.domain.repository.RefundReservationRepository;
import java.util.Objects;
import java.util.Optional;

/**
 * Reconciles refund reservations with authoritative payment outcomes.
 * UNKNOWN outcomes never release the reservation.
 */
public class RefundReservationSagaCoordinator {

  private final RefundReservationRepository reservations;
  private final PaymentRefundPort paymentRefundPort;

  public RefundReservationSagaCoordinator(
      RefundReservationRepository reservations, PaymentRefundPort paymentRefundPort) {
    this.reservations = Objects.requireNonNull(reservations, "reservations must not be null");
    this.paymentRefundPort = Objects.requireNonNull(paymentRefundPort, "paymentRefundPort must not be null");
  }

  public Optional<RefundAmountReservation> advance(long tenantId, String refundRequestId) {
    Optional<RefundAmountReservation> found = reservations.findByRequestId(tenantId, refundRequestId);
    if (found.isEmpty()) {
      return Optional.empty();
    }
    RefundAmountReservation reservation = found.get();
    if (reservation.status != RefundReservationStatus.RESERVED) {
      return Optional.of(reservation);
    }
    PaymentRefundPort.Outcome outcome = paymentRefundPort.queryRefund(tenantId, refundRequestId);
    if (outcome == null) {
      outcome = PaymentRefundPort.Outcome.UNKNOWN;
    }
    switch (outcome) {
      case CONFIRMED -> reservation.confirm(reservation.reservedAmount);
      case FAILED -> reservation.release();
      case UNKNOWN -> reservation.keepReservedOnUnknown();
    }
    reservations.save(reservation);
    return Optional.of(reservation);
  }
}
