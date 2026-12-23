package com.company.alop.billing.api.event;

import java.math.BigDecimal;

public record PropertyManagementFeeBilled(long billId, String billNo,
    BigDecimal chargeableArea, BigDecimal amount, String currency) {
  public PropertyManagementFeeBilled {
    if (billId <= 0 || billNo == null || billNo.isBlank() || chargeableArea == null
        || chargeableArea.signum() < 0 || amount == null || amount.signum() < 0
        || currency == null || currency.length() != 3) {
      throw new IllegalArgumentException("Invalid PropertyManagementFeeBilled data");
    }
  }
}
