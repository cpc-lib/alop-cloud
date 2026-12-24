package com.company.alop.payment.application.query;

public record ListRefundsByPaymentQuery(long tenantId, String paymentNo) {
  public ListRefundsByPaymentQuery {
    if (tenantId <= 0 || paymentNo == null || paymentNo.isBlank()) {
      throw new IllegalArgumentException("tenantId and paymentNo are required");
    }
  }
}
