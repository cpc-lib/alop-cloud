package com.company.alop.ap.api.dto;

import java.math.BigDecimal;

/** API item for an AP payment request. */
public record PaymentRequestItemDto(long payableId, BigDecimal amount) {
  public PaymentRequestItemDto {
    if (payableId <= 0 || amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("payableId and positive amount are required");
    }
    if (amount.scale() > 2) {
      throw new IllegalArgumentException("amount must use at most two decimal places");
    }
    amount = amount.setScale(2);
  }
}
