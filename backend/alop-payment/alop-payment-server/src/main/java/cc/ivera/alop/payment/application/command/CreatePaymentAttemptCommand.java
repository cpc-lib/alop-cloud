package cc.ivera.alop.payment.application.command;

import cc.ivera.alop.payment.api.enums.PaymentChannel;
import cc.ivera.alop.payment.api.enums.PaymentMethod;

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
