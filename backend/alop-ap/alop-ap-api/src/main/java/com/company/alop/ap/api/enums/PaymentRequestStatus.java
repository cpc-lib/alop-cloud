package com.company.alop.ap.api.enums;

/** PaymentRequest lifecycle states. */
public enum PaymentRequestStatus {
  DRAFT,
  PENDING_APPROVAL,
  APPROVED,
  PROCESSING,
  SUCCESS,
  FAILED,
  UNKNOWN,
  REJECTED,
  CANCELLED
}
