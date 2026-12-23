package com.company.alop.finance.api.enums;

public enum ReceivableStatus {
  OPEN,
  PARTIALLY_SETTLED,
  SETTLED,
  OVERDUE,
  WRITTEN_OFF;

  public boolean isTerminal() {
    return this == SETTLED || this == WRITTEN_OFF;
  }
}
