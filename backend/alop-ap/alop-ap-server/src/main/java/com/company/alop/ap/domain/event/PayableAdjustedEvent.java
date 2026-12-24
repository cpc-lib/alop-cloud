package com.company.alop.ap.domain.event;

import com.company.alop.ap.api.event.ApEventType;
import com.company.alop.ap.domain.model.Money;
import java.time.Instant;
import java.util.Objects;

/** Domain event emitted when a Payable receives a positive or negative adjustment. */
public record PayableAdjustedEvent(
    String eventId,
    long tenantId,
    long payableId,
    Money adjustmentDelta,
    Money newPayableAmount,
    Money newOutstandingAmount,
    String reason,
    Instant occurredAt) implements ApDomainEvent {
  public PayableAdjustedEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || payableId <= 0
        || reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("PayableAdjustedEvent fields are invalid");
    }
    Objects.requireNonNull(adjustmentDelta, "adjustmentDelta must not be null");
    Objects.requireNonNull(newPayableAmount, "newPayableAmount must not be null");
    Objects.requireNonNull(newOutstandingAmount, "newOutstandingAmount must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public ApEventType eventType() {
    return ApEventType.PAYABLE_ADJUSTED;
  }
}
