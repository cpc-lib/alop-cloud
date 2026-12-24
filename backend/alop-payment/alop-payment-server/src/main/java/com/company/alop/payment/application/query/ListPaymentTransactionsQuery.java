package com.company.alop.payment.application.query;

public record ListPaymentTransactionsQuery(long tenantId, String paymentNo) {
  public ListPaymentTransactionsQuery {
    if (tenantId <= 0 || paymentNo == null || paymentNo.isBlank()) {
      throw new IllegalArgumentException("tenantId and paymentNo are required");
    }
  }
}
