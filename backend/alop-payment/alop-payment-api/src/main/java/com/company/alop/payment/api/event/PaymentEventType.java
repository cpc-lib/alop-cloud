package com.company.alop.payment.api.event;

public enum PaymentEventType {
  PAYMENT_CREATED("payment.payment.created.v1"),
  PAYMENT_SUCCEEDED("payment.payment.succeeded.v1"),
  PAYMENT_UNKNOWN("payment.payment.unknown.v1"),
  PAYMENT_CLOSED("payment.payment.closed.v1"),
  REFUND_SUCCEEDED("payment.refund.succeeded.v1"),
  REFUND_FAILED("payment.refund.failed.v1");

  private final String value;

  PaymentEventType(String value) { this.value = value; }

  public String value() { return value; }
}
