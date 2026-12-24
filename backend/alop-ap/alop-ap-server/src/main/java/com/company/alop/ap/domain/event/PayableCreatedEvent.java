package com.company.alop.ap.domain.event;

import com.company.alop.ap.api.event.ApEventType;
import com.company.alop.ap.domain.model.Money;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/** Domain event emitted when a new AP Payable is opened ({@code ap.payable.created.v1}). */
public record PayableCreatedEvent(
    String eventId,
    long tenantId,
    long payableId,
    String payableNo,
    long supplierId,
    String sourceType,
    long sourceId,
    Money originalAmount,
    LocalDate dueDate,
    Instant occurredAt) implements ApDomainEvent {
  public PayableCreatedEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || payableId <= 0
        || payableNo == null || payableNo.isBlank() || supplierId <= 0
        || sourceType == null || sourceType.isBlank() || sourceId <= 0) {
      throw new IllegalArgumentException("PayableCreatedEvent fields are invalid");
    }
    Objects.requireNonNull(originalAmount, "originalAmount must not be null");
    Objects.requireNonNull(dueDate, "dueDate must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public ApEventType eventType() {
    return ApEventType.PAYABLE_CREATED;
  }
}
