package cc.ivera.alop.payment.application.command;

import cc.ivera.alop.payment.api.dto.Money;
import cc.ivera.alop.payment.api.dto.PaymentBusinessTarget;
import cc.ivera.alop.payment.api.enums.PaymentChannel;
import cc.ivera.alop.payment.api.enums.PaymentScene;
import java.util.List;

public record CreatePaymentOrderCommand(
    long tenantId,
    long customerId,
    PaymentScene paymentScene,
    PaymentChannel channel,
    Money clientExpectedAmount,
    String subject,
    String description,
    String idempotencyKey,
    List<PaymentBusinessTarget> targets) {
  public CreatePaymentOrderCommand {
    if (tenantId <= 0 || customerId <= 0 || paymentScene == null || channel == null
        || idempotencyKey == null || idempotencyKey.isBlank() || targets == null || targets.isEmpty()) {
      throw new IllegalArgumentException("create payment order command fields are required");
    }
  }
}
