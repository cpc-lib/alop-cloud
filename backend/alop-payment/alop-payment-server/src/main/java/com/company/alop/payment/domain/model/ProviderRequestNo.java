package com.company.alop.payment.domain.model;

public record ProviderRequestNo(String value) {
  public ProviderRequestNo {
    if (value == null || value.isBlank() || value.trim().length() > 128) throw new IllegalArgumentException("providerRequestNo is required");
    value = value.trim();
  }
  @Override public String toString() { return value; }
}
