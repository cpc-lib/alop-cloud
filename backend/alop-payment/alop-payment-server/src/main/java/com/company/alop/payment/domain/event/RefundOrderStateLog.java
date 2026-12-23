package com.company.alop.payment.domain.event;

import java.time.Instant;

public record RefundOrderStateLog(
    long tenantId, long refundOrderId, String fromStatus, String toStatus,
    String statusSource, String reasonCode, String evidenceType, String evidenceId,
    String traceId, Instant createdAt) {
  public RefundOrderStateLog {
    if (tenantId <= 0 || refundOrderId <= 0 || toStatus == null || toStatus.isBlank()
        || statusSource == null || statusSource.isBlank() || createdAt == null) {
      throw new IllegalArgumentException("refund state log fields are required");
    }
  }
}
