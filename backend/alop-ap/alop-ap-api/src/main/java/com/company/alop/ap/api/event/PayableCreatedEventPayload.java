package com.company.alop.ap.api.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Objects;

/** Event payload for {@code ap.payable.created.v1}. */
public record PayableCreatedEventPayload(
    String eventId,
    long tenantId,
    long payableId,
    String payableNo,
    long supplierId,
    String sourceType,
    long sourceId,
    String currency,
    BigDecimal originalAmount,
    LocalDate dueDate,
    Instant occurredAt) {
  public PayableCreatedEventPayload {
    if (eventId == null || eventId.isBlank()
        || tenantId <= 0
        || payableId <= 0
        || payableNo == null || payableNo.isBlank()
        || supplierId <= 0
        || sourceType == null || sourceType.isBlank()
        || sourceId <= 0
        || currency == null || currency.trim().length() != 3
        || originalAmount == null || originalAmount.signum() <= 0
        || dueDate == null) {
      throw new IllegalArgumentException("PayableCreatedEventPayload fields are invalid");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    eventId = eventId.trim();
    payableNo = payableNo.trim();
    sourceType = sourceType.trim();
    currency = currency.trim().toUpperCase(Locale.ROOT);
    originalAmount = originalAmount.setScale(2);
  }
}
