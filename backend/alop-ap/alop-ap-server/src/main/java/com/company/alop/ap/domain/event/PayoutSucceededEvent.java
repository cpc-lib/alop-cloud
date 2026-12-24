package com.company.alop.ap.domain.event;

import com.company.alop.ap.api.event.ApEventType;
import com.company.alop.ap.domain.model.Money;
import java.time.Instant;
import java.util.Objects;

/** Domain event emitted when a payout succeeds (including late provider success recovery). */
public record PayoutSucceededEvent(
    String eventId,
    long tenantId,
    String payoutNo,
    long requestId,
    String channel,
    String providerMerchantId,
    String channelTradeNo,
    Money amount,
    boolean lateSuccess,
    Instant occurredAt) implements ApDomainEvent {
  public PayoutSucceededEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || requestId <= 0
        || payoutNo == null || payoutNo.isBlank()
        || channel == null || channel.isBlank()
        || providerMerchantId == null || providerMerchantId.isBlank()
        || channelTradeNo == null || channelTradeNo.isBlank()) {
      throw new IllegalArgumentException("PayoutSucceededEvent fields are invalid");
    }
    Objects.requireNonNull(amount, "amount must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public ApEventType eventType() {
    return ApEventType.PAYOUT_SUCCEEDED;
  }
}
