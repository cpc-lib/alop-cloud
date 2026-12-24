package com.company.alop.payment.application.command;

import com.company.alop.payment.api.enums.PaymentChannel;
import java.math.BigDecimal;
import java.time.Instant;

public record RecordLatePaymentSuccessCommand(
    long tenantId,
    String paymentNo,
    PaymentChannel channel,
    String channelTradeNo,
    BigDecimal amount,
    String currency,
    String rawPayloadHash,
    Instant occurredAt) {
  public RecordLatePaymentSuccessCommand {
    if (tenantId <= 0 || paymentNo == null || paymentNo.isBlank() || channel == null
        || channelTradeNo == null || channelTradeNo.isBlank() || amount == null
        || currency == null || occurredAt == null) {
      throw new IllegalArgumentException("record late payment success command fields are required");
    }
  }
}
