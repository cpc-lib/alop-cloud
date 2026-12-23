package com.company.alop.ap.api.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/** API command for creating an AP payment request. */
public record CreatePaymentRequest(
    String currency, List<PaymentRequestItemDto> items, String reason) {
  public CreatePaymentRequest {
    if (currency == null || currency.isBlank() || currency.trim().length() != 3) {
      throw new IllegalArgumentException("currency must be an ISO-4217 code");
    }
    if (items == null || items.isEmpty()) {
      throw new IllegalArgumentException("items must not be empty");
    }
    currency = currency.trim().toUpperCase(Locale.ROOT);
    items = List.copyOf(items);
  }

  public BigDecimal requestedAmount() {
    return items.stream().map(PaymentRequestItemDto::amount)
        .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
  }
}
