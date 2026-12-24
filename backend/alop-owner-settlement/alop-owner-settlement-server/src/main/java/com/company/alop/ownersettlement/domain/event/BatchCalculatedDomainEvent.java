package com.company.alop.ownersettlement.domain.event;

import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import java.time.Instant;
import java.time.LocalDate;

public record BatchCalculatedDomainEvent(
    String eventId,
    long tenantId,
    long batchId,
    String batchNo,
    long ownerId,
    LocalDate periodStart,
    LocalDate periodEnd,
    MoneyAmount grossEligibleAmount,
    MoneyAmount deductionAmount,
    MoneyAmount payableAmount,
    String currency,
    Instant occurredAt) implements OwnerSettlementDomainEvent {

  @Override
  public String eventType() {
    return "OwnerSettlementBatchCreated";
  }
}
