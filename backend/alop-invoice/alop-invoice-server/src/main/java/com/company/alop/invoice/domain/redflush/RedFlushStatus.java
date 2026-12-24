package com.company.alop.invoice.domain.redflush;

/** Lifecycle state of a red-flush application. */
public enum RedFlushStatus {
  DRAFT,
  SUBMITTED,
  APPROVED,
  PROCESSING,
  UNKNOWN,
  SUCCEEDED,
  FAILED,
  REJECTED
}
