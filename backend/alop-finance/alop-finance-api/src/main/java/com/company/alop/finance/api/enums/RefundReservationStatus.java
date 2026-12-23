package com.company.alop.finance.api.enums;

public enum RefundReservationStatus {
  RESERVED,
  CONFIRMED,
  RELEASED,
  EXPIRED;

  public boolean isTerminal() {
    return this == CONFIRMED || this == RELEASED || this == EXPIRED;
  }
}
