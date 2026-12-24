package com.company.alop.ownersettlement.api.enums;

/** Status of the OwnerPayable link tracked against the AP bounded context (INV-OS-7). */
public enum OwnerPayableStatus {
  PENDING,
  CREATED,
  PAYING,
  PAID,
  FAILED,
  UNKNOWN,
  CANCELLED
}
