package com.company.alop.ownersettlement.api.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Stage event emitted via outbox when a settlement batch is calculated. */
public record BatchCreatedStageEvent(
    String eventId,
    String eventType,
    long tenantId,
    long batchId,
    String batchNo,
    long ownerId,
    LocalDate periodStart,
    LocalDate periodEnd,
    BigDecimal grossEligibleAmount,
    BigDecimal deductionAmount,
    BigDecimal payableAmount,
    String currency,
    Instant occurredAt) {

  public static final String EVENT_TYPE = "OwnerSettlementBatchCreated";
}
