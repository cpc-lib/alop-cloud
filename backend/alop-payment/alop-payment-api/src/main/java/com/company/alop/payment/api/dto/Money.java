package com.company.alop.payment.api.dto;

import java.math.BigDecimal;

public record Money(BigDecimal amount, String currency) {
  public Money {
    if (amount == null || amount.scale() > 2 || currency == null || currency.trim().length() != 3) {
      throw new IllegalArgumentException("amount and ISO-4217 currency are required");
    }
    currency = currency.trim().toUpperCase(java.util.Locale.ROOT);
  }
}
