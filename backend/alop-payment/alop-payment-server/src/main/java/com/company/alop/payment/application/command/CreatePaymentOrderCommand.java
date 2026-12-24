package com.company.alop.payment.application.command;

import com.company.alop.payment.api.dto.Money;
import com.company.alop.payment.api.dto.PaymentBusinessTarget;
import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentScene;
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
