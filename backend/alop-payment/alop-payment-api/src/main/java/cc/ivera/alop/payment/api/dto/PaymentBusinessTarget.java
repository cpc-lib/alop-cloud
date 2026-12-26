package cc.ivera.alop.payment.api.dto;

import cc.ivera.alop.payment.api.enums.BusinessType;

public record PaymentBusinessTarget(BusinessType businessType, long businessId, String expectedAmount) {
  public PaymentBusinessTarget {
    if (businessType == null || businessId <= 0) {
      throw new IllegalArgumentException("businessType and businessId are required");
    }
  }
}
