package com.company.alop.ap.domain.event;

import com.company.alop.ap.api.event.ApEventType;
import com.company.alop.ap.domain.model.Money;
import java.time.Instant;
import java.util.Objects;

/** Domain event emitted when a payout reaches definitive FAILED/CLOSED state and reservation is released. */
public record PayoutFailedEvent(
    String eventId,
    long tenantId,
    String payoutNo,
    long requestId,
    String channel,
    Money amount,
    String reason,
    Instant occurredAt) implements ApDomainEvent {
  public PayoutFailedEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || requestId <= 0
        || payoutNo == null || payoutNo.isBlank() || channel == null || channel.isBlank()) {
      throw new IllegalArgumentException("PayoutFailedEvent fields are invalid");
    }
    Objects.requireNonNull(amount, "amount must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public ApEventType eventType() {
    return ApEventType.PAYOUT_FAILED;
  }
}
