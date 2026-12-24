package com.company.alop.ownersettlement.domain.model;

/** Stable domain error codes defined by spec/alop-v7.0/02-domain/owner-settlement/DOMAIN-SPEC.md. */
public final class OwnerSettlementErrors {

  public static final String OS_SOURCE_ALREADY_CONSUMED = "OS_SOURCE_ALREADY_CONSUMED";
  public static final String OS_BATCH_IMMUTABLE = "OS_BATCH_IMMUTABLE";
  public static final String OS_STATEMENT_NOT_APPROVABLE = "OS_STATEMENT_NOT_APPROVABLE";
  public static final String OS_RULE_INTERVAL_OVERLAP = "OS_RULE_INTERVAL_OVERLAP";
  public static final String OS_AGREEMENT_INTERVAL_OVERLAP = "OS_AGREEMENT_INTERVAL_OVERLAP";
  public static final String OS_AGREEMENT_NOT_EFFECTIVE = "OS_AGREEMENT_NOT_EFFECTIVE";
  public static final String OS_PAYABLE_NEGATIVE = "OS_PAYABLE_NEGATIVE";
  public static final String OS_INVALID_STATE_TRANSITION = "OS_INVALID_STATE_TRANSITION";
  public static final String OS_ORPHAN_ITEM = "OS_ORPHAN_ITEM";
  public static final String OS_TENANT_ISOLATION_VIOLATION = "OS_TENANT_ISOLATION_VIOLATION";
  public static final String OS_OPTIMISTIC_LOCK_CONFLICT = "OS_OPTIMISTIC_LOCK_CONFLICT";
  public static final String OS_INVALID_RULE_PARAMS = "OS_INVALID_RULE_PARAMS";
  public static final String OS_CANCELLATION_NOT_ALLOWED = "OS_CANCELLATION_NOT_ALLOWED";

  private OwnerSettlementErrors() {}
}
