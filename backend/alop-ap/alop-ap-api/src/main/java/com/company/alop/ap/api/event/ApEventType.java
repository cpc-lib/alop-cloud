package com.company.alop.ap.api.event;

/** Canonical AP event routing keys and names. */
public enum ApEventType {
  PAYABLE_CREATED("ap.payable.created.v1"),
  PAYABLE_ADJUSTED("ap.payable.adjusted.v1"),
  PAYABLE_STATUS_CHANGED("ap.payable.status-changed.v1"),
  PAYMENT_REQUEST_CREATED("ap.payment-request.created.v1"),
  PAYMENT_REQUEST_APPROVED("ap.payment-request.approved.v1"),
  PAYOUT_SUCCEEDED("ap.payout.succeeded.v1"),
  PAYOUT_FAILED("ap.payout.failed.v1"),
  PAYOUT_UNKNOWN("ap.payout.unknown.v1");

  private final String routingKey;

  ApEventType(String routingKey) {
    this.routingKey = routingKey;
  }

  public String routingKey() {
    return routingKey;
  }
}
