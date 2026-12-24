package com.company.alop.payment.application.command;

import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentMethod;

public record CreatePaymentAttemptCommand(
    long tenantId,
    String paymentNo,
    PaymentChannel channel,
    PaymentMethod paymentMethod,
    String attemptRequestId) {
  public CreatePaymentAttemptCommand {
    if (tenantId <= 0 || paymentNo == null || paymentNo.isBlank() || channel == null
        || paymentMethod == null || attemptRequestId == null || attemptRequestId.isBlank()) {
      throw new IllegalArgumentException("create payment attempt command fields are required");
    }
  }
}
