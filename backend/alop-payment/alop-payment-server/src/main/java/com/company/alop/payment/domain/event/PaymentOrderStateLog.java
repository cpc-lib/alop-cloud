package com.company.alop.payment.domain.event;

import java.time.Instant;

public record PaymentOrderStateLog(
    long tenantId, long paymentOrderId, String fromStatus, String toStatus,
    String statusSource, String reasonCode, String evidenceType, String evidenceId,
    String traceId, Instant createdAt) {
  public PaymentOrderStateLog {
    if (tenantId <= 0 || paymentOrderId <= 0 || toStatus == null || toStatus.isBlank()
        || statusSource == null || statusSource.isBlank() || createdAt == null) {
      throw new IllegalArgumentException("payment state log fields are required");
    }
  }
}
