package com.company.alop.crm.api.enums;

/** Quotation version lifecycle states from crm STATE-MACHINE.md. */
public enum QuotationStatus {
  DRAFT,
  PENDING_APPROVAL,
  APPROVED,
  SENT,
  ACCEPTED,
  REJECTED,
  EXPIRED
}
