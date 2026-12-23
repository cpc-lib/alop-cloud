package com.company.alop.billing.api.event;

import java.math.BigDecimal;

public record UtilityChargeBilled(long billId, String billNo, String chargeType,
    BigDecimal usage, BigDecimal amount, String currency, Long meterId, Long readingId) {
  public UtilityChargeBilled {
    if (billId <= 0 || billNo == null || billNo.isBlank() || chargeType == null || chargeType.isBlank()
        || usage == null || usage.signum() < 0 || amount == null || amount.signum() < 0
        || currency == null || currency.length() != 3) {
      throw new IllegalArgumentException("Invalid UtilityChargeBilled data");
    }
  }
}
