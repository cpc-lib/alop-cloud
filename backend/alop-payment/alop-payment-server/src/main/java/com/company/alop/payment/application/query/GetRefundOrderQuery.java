package com.company.alop.payment.application.query;

public record GetRefundOrderQuery(long tenantId, String refundNo) {
  public GetRefundOrderQuery {
    if (tenantId <= 0 || refundNo == null || refundNo.isBlank()) {
      throw new IllegalArgumentException("tenantId and refundNo are required");
    }
  }
}
