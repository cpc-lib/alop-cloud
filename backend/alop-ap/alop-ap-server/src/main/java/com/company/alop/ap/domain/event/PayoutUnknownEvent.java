package com.company.alop.ap.domain.event;

import com.company.alop.ap.api.event.ApEventType;
import com.company.alop.ap.domain.model.Money;
import java.time.Instant;
import java.util.Objects;

/** Domain event emitted when a payout enters UNKNOWN state (reservation kept; no blind retry). */
public record PayoutUnknownEvent(
    String eventId,
    long tenantId,
    String payoutNo,
    long requestId,
    String channel,
    String providerRequestNo,
    Money amount,
    Instant occurredAt) implements ApDomainEvent {
  public PayoutUnknownEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || requestId <= 0
        || payoutNo == null || payoutNo.isBlank()
        || channel == null || channel.isBlank()
        || providerRequestNo == null || providerRequestNo.isBlank()) {
      throw new IllegalArgumentException("PayoutUnknownEvent fields are invalid");
    }
    Objects.requireNonNull(amount, "amount must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public ApEventType eventType() {
    return ApEventType.PAYOUT_UNKNOWN;
  }
}
