package com.company.alop.payment.domain.paymentorder;

import com.company.alop.payment.api.enums.BusinessType;
import com.company.alop.payment.domain.model.Money;

public record PaymentBusinessRelation(
    long tenantId, long paymentOrderId, BusinessType businessType, long businessId,
    String businessNoSnapshot, String chargeTypeSnapshot, Money expectedAmount) {
  public PaymentBusinessRelation {
    if (tenantId <= 0 || paymentOrderId <= 0 || businessType == null || businessId <= 0
        || expectedAmount == null || expectedAmount.isZero()) {
      throw new IllegalArgumentException("payment business relation fields are required");
    }
  }
}
