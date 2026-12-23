package com.company.alop.payment.api.dto;

import com.company.alop.payment.api.enums.PaymentMethod;

public record CreatePaymentAttemptRequest(PaymentMethod paymentMethod, String returnUrl) {
  public CreatePaymentAttemptRequest {
    if (paymentMethod == null) {
      throw new IllegalArgumentException("paymentMethod is required");
    }
  }
}
