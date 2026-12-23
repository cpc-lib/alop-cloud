package com.company.alop.payment.domain.model;

public record RefundNo(String value) {
  public RefundNo {
    if (value == null || value.isBlank() || value.trim().length() > 64) throw new IllegalArgumentException("refundNo is required");
    value = value.trim();
  }
  @Override public String toString() { return value; }
}
