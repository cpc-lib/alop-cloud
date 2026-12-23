package com.company.alop.ap.domain.model;

import com.company.alop.ap.api.enums.PayableStatus;
import java.util.Objects;

/** Read-only payable facts rechecked while submitting or executing a request. */
public record PayableAvailability(
    long payableId, long supplierId, Money outstandingAmount, PayableStatus status) {
  public PayableAvailability {
    if (payableId <= 0 || supplierId <= 0 || outstandingAmount == null || status == null) {
      throw new IllegalArgumentException("payable availability fields are required");
    }
    if (outstandingAmount.isNegative()) {
      throw new IllegalArgumentException("outstanding amount cannot be negative");
    }
  }

  public boolean isTerminal() {
    return status == PayableStatus.PAID
        || status == PayableStatus.CANCELLED
        || status == PayableStatus.WRITTEN_OFF;
  }
}
