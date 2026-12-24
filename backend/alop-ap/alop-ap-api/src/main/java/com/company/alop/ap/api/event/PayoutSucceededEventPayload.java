package com.company.alop.ap.api.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

/** Event payload for confirmed AP payout execution facts ({@code ap.payout.succeeded.v1}). */
public record PayoutSucceededEventPayload(
    String eventId,
    long tenantId,
    String payoutNo,
    long paymentRequestId,
    String channel,
    String providerMerchantId,
    String channelTradeNo,
    String currency,
    BigDecimal amount,
    boolean lateSuccess,
    Instant occurredAt) {
  public PayoutSucceededEventPayload {
    if (eventId == null || eventId.isBlank()
        || tenantId <= 0
        || payoutNo == null || payoutNo.isBlank()
        || paymentRequestId <= 0
        || channel == null || channel.isBlank()
        || providerMerchantId == null || providerMerchantId.isBlank()
        || channelTradeNo == null || channelTradeNo.isBlank()
        || currency == null || currency.trim().length() != 3
        || amount == null || amount.signum() <= 0) {
      throw new IllegalArgumentException("PayoutSucceededEventPayload fields are invalid");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    eventId = eventId.trim();
    payoutNo = payoutNo.trim();
    channel = channel.trim();
    providerMerchantId = providerMerchantId.trim();
    channelTradeNo = channelTradeNo.trim();
    currency = currency.trim().toUpperCase(Locale.ROOT);
    amount = amount.setScale(2);
  }
}
