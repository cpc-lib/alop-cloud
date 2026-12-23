package com.company.alop.reservation.domain.model;

import com.company.alop.framework.common.error.ErrorDefinition;

public final class ReservationErrors {
  public static final ErrorDefinition INVALID_STATE =
      new ErrorDefinition("RESERVATION_INVALID_STATE", 409, false,
          "Reservation state does not allow this operation");

  private ReservationErrors() {
  }
}
