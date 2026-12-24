package com.company.alop.billing.application.query;

public record GetBillDetailQuery(long tenantId, long billId) {
  public GetBillDetailQuery {
    if (tenantId <= 0 || billId <= 0) {
      throw new IllegalArgumentException("Invalid GetBillDetailQuery");
    }
  }
}
