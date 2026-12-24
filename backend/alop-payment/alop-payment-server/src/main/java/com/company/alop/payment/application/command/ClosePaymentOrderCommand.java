package com.company.alop.payment.application.command;

public record ClosePaymentOrderCommand(
    long tenantId, String paymentNo, String closeRequestId, String reasonCode) {
  public ClosePaymentOrderCommand {
    if (tenantId <= 0 || paymentNo == null || paymentNo.isBlank()
        || closeRequestId == null || closeRequestId.isBlank()
        || reasonCode == null || reasonCode.isBlank()) {
      throw new IllegalArgumentException("close payment order command fields are required");
    }
  }
}
