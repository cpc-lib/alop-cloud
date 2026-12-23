package com.company.alop.agreement.api.enums;

/** Agreement lifecycle states defined by agreement STATE-MACHINE.md. */
public enum AgreementStatus {
  DRAFT,
  PENDING_APPROVAL,
  APPROVED,
  WAITING_SIGNATURE,
  SIGNED,
  EFFECTIVE,
  EXPIRING,
  EXPIRED,
  TERMINATING,
  TERMINATED,
  CLOSED;

  public boolean isTerminal() {
    return this == CLOSED;
  }

  public boolean isSignedOrLater() {
    return this == SIGNED
        || this == EFFECTIVE
        || this == EXPIRING
        || this == EXPIRED
        || this == TERMINATING
        || this == TERMINATED
        || this == CLOSED;
  }
}
