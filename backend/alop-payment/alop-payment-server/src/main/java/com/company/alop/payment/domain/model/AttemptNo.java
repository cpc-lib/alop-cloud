package com.company.alop.payment.domain.model;

public record AttemptNo(String value) {
  public AttemptNo {
    if (value == null || value.isBlank() || value.trim().length() > 64) throw new IllegalArgumentException("attemptNo is required");
    value = value.trim();
  }
  @Override public String toString() { return value; }
}
