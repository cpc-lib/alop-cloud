package com.company.alop.payment.domain.model;

public record PaymentNo(String value) {
  public PaymentNo {
    if (value == null || value.isBlank() || value.trim().length() > 64) {
      throw new IllegalArgumentException("paymentNo is required");
    }
    value = value.trim();
  }
  @Override public String toString() { return value; }
}
