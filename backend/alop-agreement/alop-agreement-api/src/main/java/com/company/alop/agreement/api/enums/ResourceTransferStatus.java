package com.company.alop.agreement.api.enums;

/** Resource transfer (change room) states from RESOURCE-TRANSFER-SPEC.md. */
public enum ResourceTransferStatus {
  DRAFT,
  QUOTED,
  TARGET_HELD,
  PENDING_APPROVAL,
  APPROVED,
  WAITING_SIGNATURE,
  SCHEDULED,
  EXECUTING,
  COMPLETED,
  CANCELLED,
  FAILED;

  public boolean isFinal() {
    return this == COMPLETED || this == CANCELLED || this == FAILED;
  }
}
