package com.company.alop.payment.api.dto;

import com.company.alop.payment.api.enums.PaymentMethod;
import java.util.List;

public record CreatePaymentRequest(
    List<PaymentBusinessTarget> targets, PaymentMethod paymentMethod,
    String expectedTotalAmount, String subject, String returnUrl) {
  public CreatePaymentRequest {
    if (targets == null || targets.isEmpty() || paymentMethod == null) {
      throw new IllegalArgumentException("targets and paymentMethod are required");
    }
  }
}
