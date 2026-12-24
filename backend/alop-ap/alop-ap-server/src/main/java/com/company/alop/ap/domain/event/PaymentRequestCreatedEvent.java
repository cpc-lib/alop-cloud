package com.company.alop.ap.domain.event;

import com.company.alop.ap.api.event.ApEventType;
import com.company.alop.ap.domain.model.Money;
import java.time.Instant;
import java.util.Objects;

/** Domain event emitted when a PaymentRequest is created and submitted for approval. */
public record PaymentRequestCreatedEvent(
    String eventId,
    long tenantId,
    long requestId,
    String requestNo,
    long supplierId,
    Money requestedAmount,
    Instant occurredAt) implements ApDomainEvent {
  public PaymentRequestCreatedEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || requestId <= 0
        || requestNo == null || requestNo.isBlank() || supplierId <= 0) {
      throw new IllegalArgumentException("PaymentRequestCreatedEvent fields are invalid");
    }
    Objects.requireNonNull(requestedAmount, "requestedAmount must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public ApEventType eventType() {
    return ApEventType.PAYMENT_REQUEST_CREATED;
  }
}
