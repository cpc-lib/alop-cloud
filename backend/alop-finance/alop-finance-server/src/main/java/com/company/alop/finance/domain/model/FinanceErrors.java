package com.company.alop.finance.domain.model;

import com.company.alop.framework.common.error.ErrorDefinition;

public final class FinanceErrors {

  public static final ErrorDefinition NOT_FOUND =
      new ErrorDefinition("FINANCE_NOT_FOUND", 404, false, "Finance record not found");
  public static final ErrorDefinition INVALID_STATE_TRANSITION =
      new ErrorDefinition("FINANCE_INVALID_STATE_TRANSITION", 409, false, "Finance state transition is not allowed");
  public static final ErrorDefinition INVALID_MONEY =
      new ErrorDefinition("FINANCE_INVALID_MONEY", 400, false, "Money amount must be positive and have at most two decimals");
  public static final ErrorDefinition CUSTOMER_MISMATCH =
      new ErrorDefinition("FINANCE_CUSTOMER_MISMATCH", 409, false, "Collection and receivable belong to different customers");
  public static final ErrorDefinition CURRENCY_MISMATCH =
      new ErrorDefinition("FINANCE_CURRENCY_MISMATCH", 409, false, "Currency does not match the target account");
  public static final ErrorDefinition ALLOCATION_EXCEEDS =
      new ErrorDefinition("FINANCE_ALLOCATION_EXCEEDS", 409, false, "Allocation exceeds available collection or outstanding amount");
  public static final ErrorDefinition LEDGER_UNBALANCED =
      new ErrorDefinition("FINANCE_LEDGER_UNBALANCED", 422, false, "Ledger entry debit and credit totals must balance");
  public static final ErrorDefinition DEPOSIT_BALANCE_INSUFFICIENT =
      new ErrorDefinition("DEPOSIT_BALANCE_INSUFFICIENT", 409, false, "Security deposit available balance is insufficient");
  public static final ErrorDefinition REFUND_RESERVATION_INVALID =
      new ErrorDefinition("FINANCE_REFUND_RESERVATION_INVALID", 409, false, "Refund reservation state or amount is invalid");
  public static final ErrorDefinition DUPLICATE_OPERATION =
      new ErrorDefinition("FINANCE_DUPLICATE_OPERATION", 409, false, "Finance operation has already been applied");
  public static final ErrorDefinition INVALID_ARGUMENT =
      new ErrorDefinition("FINANCE_INVALID_ARGUMENT", 400, false, "Finance argument is invalid");

  private FinanceErrors() {}
}
