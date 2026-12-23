package com.company.alop.finance.api.enums;

public enum UnidentifiedCollectionStatus {
  OPEN,
  MATCH_CANDIDATE,
  CLAIM_PENDING_APPROVAL,
  CLAIMED,
  REFUND_PENDING,
  REFUNDED,
  CLOSED;

  public boolean isTerminal() {
    return this == CLOSED;
  }
}
