package com.company.alop.payment.application.command;

import com.company.alop.payment.api.enums.PaymentChannel;
import java.math.BigDecimal;
import java.time.Instant;

public record HandlePaymentCallbackCommand(
    PaymentChannel channel,
    String rawBody,
    String signatureHeader,
    String bodyHash,
    String paymentNo,
    String channelTradeNo,
    String providerMerchantId,
    String providerAppId,
    BigDecimal amount,
    String currency,
    Instant receivedAt) {
  public HandlePaymentCallbackCommand {
    if (channel == null || rawBody == null || bodyHash == null || bodyHash.isBlank()
        || receivedAt == null) {
      throw new IllegalArgumentException("handle payment callback command fields are required");
    }
  }
}
