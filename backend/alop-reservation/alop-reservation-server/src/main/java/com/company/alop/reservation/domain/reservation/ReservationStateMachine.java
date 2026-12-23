package com.company.alop.reservation.domain.reservation;

import com.company.alop.reservation.api.enums.ReservationStatus;

public final class ReservationStateMachine {

  private ReservationStateMachine() {
  }

  public static boolean canTransition(ReservationStatus current, ReservationStatus target) {
    return switch (current) {
      case PENDING -> target == ReservationStatus.HELD;
      case HELD -> target == ReservationStatus.CONFIRMED
          || target == ReservationStatus.EXPIRED
          || target == ReservationStatus.CANCELLED;
      case CONFIRMED -> target == ReservationStatus.CONVERTED
          || target == ReservationStatus.CANCELLED;
      case EXPIRED, CANCELLED, CONVERTED -> false;
    };
  }
}
