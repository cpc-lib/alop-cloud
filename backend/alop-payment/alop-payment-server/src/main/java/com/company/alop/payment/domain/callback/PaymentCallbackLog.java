package com.company.alop.payment.domain.callback;

import com.company.alop.payment.api.enums.PaymentChannel;
import java.time.Instant;

public record PaymentCallbackLog(
    long tenantId, PaymentChannel channel, String paymentNo, String providerTradeNo,
    String bodyHash, boolean signatureValid, String processResult, Instant receivedAt) {
  public PaymentCallbackLog {
    if (channel == null || bodyHash == null || bodyHash.isBlank() || processResult == null
        || processResult.isBlank() || receivedAt == null) {
      throw new IllegalArgumentException("callback log fields are required");
    }
  }
}
