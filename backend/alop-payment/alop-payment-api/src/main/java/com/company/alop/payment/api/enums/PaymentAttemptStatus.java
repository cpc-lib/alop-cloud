package com.company.alop.payment.api.enums;

public enum PaymentAttemptStatus {
  INITIATED, PREPAY_CREATED, USER_PAYING, SUCCESS, FAILED, UNKNOWN, CLOSED, EXPIRED;

  public boolean active() {
    return this == PREPAY_CREATED || this == USER_PAYING || this == UNKNOWN;
  }
}
