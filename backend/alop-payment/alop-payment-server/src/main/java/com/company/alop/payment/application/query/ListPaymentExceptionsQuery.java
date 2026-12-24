package com.company.alop.payment.application.query;

public record ListPaymentExceptionsQuery(long tenantId, String statusFilter, int limit) {
  public ListPaymentExceptionsQuery {
    if (tenantId <= 0 || limit <= 0) {
      throw new IllegalArgumentException("tenantId and positive limit are required");
    }
  }
}
