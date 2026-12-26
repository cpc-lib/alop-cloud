package cc.ivera.alop.payment.application.command;

import cc.ivera.alop.payment.api.dto.Money;

public record CreateRefundCommand(
    long tenantId,
    String paymentNo,
    Money refundAmount,
    String reasonCode,
    String reason,
    String idempotencyKey) {
  public CreateRefundCommand {
    if (tenantId <= 0 || paymentNo == null || paymentNo.isBlank() || refundAmount == null
        || reason == null || reason.isBlank() || idempotencyKey == null || idempotencyKey.isBlank()) {
      throw new IllegalArgumentException("create refund command fields are required");
    }
  }
}
