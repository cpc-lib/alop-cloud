package com.company.alop.payment.application.query;

public record GetPaymentAttemptQuery(long tenantId, String paymentNo, String attemptNo) {
  public GetPaymentAttemptQuery {
    if (tenantId <= 0 || paymentNo == null || paymentNo.isBlank()) {
      throw new IllegalArgumentException("tenantId and paymentNo are required");
    }
  }
}
