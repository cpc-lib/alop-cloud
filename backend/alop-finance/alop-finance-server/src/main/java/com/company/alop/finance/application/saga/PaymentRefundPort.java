package com.company.alop.finance.application.saga;

/** Port for querying the authoritative payment refund outcome. */
public interface PaymentRefundPort {

  enum Outcome { CONFIRMED, UNKNOWN, FAILED }

  Outcome queryRefund(long tenantId, String refundRequestId);
}
