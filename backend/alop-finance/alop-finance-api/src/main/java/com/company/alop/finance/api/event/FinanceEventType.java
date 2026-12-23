package com.company.alop.finance.api.event;

public enum FinanceEventType {
  RECEIVABLE_CREATED("finance.receivable.created.v1", "Receivable"),
  RECEIVABLE_DUE_REMINDER("finance.receivable.due-reminder.v1", "Receivable"),
  RECEIVABLE_OVERDUE("finance.receivable.overdue.v1", "Receivable"),
  COLLECTION_CREATED("finance.collection.created.v1", "Collection"),
  ALLOCATION_CREATED("finance.allocation.created.v1", "PaymentAllocation"),
  ALLOCATION_REVERSED("finance.allocation.reversed.v1", "PaymentAllocation"),
  RECONCILIATION_EXCEPTION_CREATED("finance.reconciliation.exception-created.v1", "ReconciliationBatch"),
  SECURITY_DEPOSIT_SETTLED("finance.security-deposit.settled.v1", "SecurityDepositAccount"),
  UNIDENTIFIED_COLLECTION_CLAIMED("finance.unidentified-collection.claimed.v1", "UnidentifiedCollection");

  private final String wireName;
  private final String aggregateType;

  FinanceEventType(String wireName, String aggregateType) {
    this.wireName = wireName;
    this.aggregateType = aggregateType;
  }

  public String wireName() {
    return wireName;
  }

  public String aggregateType() {
    return aggregateType;
  }
}
