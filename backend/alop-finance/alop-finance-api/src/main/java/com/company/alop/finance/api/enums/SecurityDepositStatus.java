package com.company.alop.finance.api.enums;

public enum SecurityDepositStatus {
  REQUIRED,
  PARTIALLY_PAID,
  PAID,
  PARTIALLY_DEDUCTED,
  REFUNDING,
  REFUNDED,
  CLOSED;

  public boolean isTerminal() {
    return this == CLOSED;
  }
}
