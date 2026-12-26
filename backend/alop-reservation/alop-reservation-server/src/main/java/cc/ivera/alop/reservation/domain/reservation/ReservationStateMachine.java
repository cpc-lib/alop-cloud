package cc.ivera.alop.reservation.domain.reservation;

import cc.ivera.alop.reservation.api.enums.ReservationStatus;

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
