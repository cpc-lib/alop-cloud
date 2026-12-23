package com.company.alop.billing.domain.model;

public final class BillingDomainException extends IllegalArgumentException {
  private final String code;

  public BillingDomainException(String code, String message) {
    super(message);
    this.code = code;
  }

  public String code() {
    return code;
  }
}
