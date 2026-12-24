package com.company.alop.ap.domain.supplierinvoice;

/** Lifecycle of a supplier invoice ingested into AP before/after payable recognition. */
public enum SupplierInvoiceStatus {
  RECEIVED,
  VERIFIED,
  PAYABLE_CREATED,
  REJECTED
}
