package com.company.alop.billing.domain.service;

import com.company.alop.billing.api.enums.ChargeType;
import com.company.alop.billing.domain.model.BillingDomainException;
import java.time.LocalDate;

/**
 * Frozen Billing idempotency key:
 * {@code agreementId+planVersion+chargeType+periodStart+periodEnd}.
 */
public record BillIdempotencyKey(
    long agreementId,
    int planVersion,
    ChargeType chargeType,
    LocalDate periodStart,
    LocalDate periodEnd) {

  public BillIdempotencyKey {
    if (agreementId <= 0 || planVersion <= 0 || chargeType == null
        || periodStart == null || periodEnd == null || periodEnd.isBefore(periodStart)) {
      throw new BillingDomainException("BILL_IDEMPOTENCY_KEY_INVALID", "Invalid bill idempotency key fields");
    }
  }

  public String asKeyString() {
    return agreementId + "+" + planVersion + "+" + chargeType.name() + "+" + periodStart + "+" + periodEnd;
  }

  public String toBillNo() {
    return "AG" + agreementId + "-V" + planVersion + "-" + chargeType.name()
        + "-" + periodStart + "_" + periodEnd;
  }
}
