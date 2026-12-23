package com.company.alop.payment.api.dto;

import com.company.alop.payment.api.enums.BusinessType;

public record PaymentBusinessTarget(BusinessType businessType, long businessId, String expectedAmount) {
  public PaymentBusinessTarget {
    if (businessType == null || businessId <= 0) {
      throw new IllegalArgumentException("businessType and businessId are required");
    }
  }
}
