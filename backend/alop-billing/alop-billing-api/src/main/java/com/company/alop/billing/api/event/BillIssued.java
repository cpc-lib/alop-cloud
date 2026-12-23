package com.company.alop.billing.api.event;

import java.math.BigDecimal;
import java.time.LocalDate;

public record BillIssued(long billId, String billNo, long agreementId, long customerId,
    String chargeType, LocalDate dueDate, BigDecimal payableAmount, String currency) {
  public BillIssued {
    if (billId <= 0 || billNo == null || billNo.isBlank() || agreementId <= 0 || customerId <= 0
        || chargeType == null || chargeType.isBlank() || dueDate == null || payableAmount == null
        || payableAmount.signum() < 0 || currency == null || currency.length() != 3) {
      throw new IllegalArgumentException("Invalid BillIssued data");
    }
  }
}
