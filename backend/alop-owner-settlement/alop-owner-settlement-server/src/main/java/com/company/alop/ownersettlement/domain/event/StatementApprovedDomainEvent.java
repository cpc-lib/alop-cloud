package com.company.alop.ownersettlement.domain.event;

import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record StatementApprovedDomainEvent(
    String eventId,
    long tenantId,
    long statementId,
    long ownerId,
    LocalDate periodStart,
    LocalDate periodEnd,
    MoneyAmount payableAmount,
    String currency,
    List<Long> batchIds,
    List<String> ruleSnapshots,
    String idempotencyKey,
    Instant occurredAt) implements OwnerSettlementDomainEvent {

  @Override
  public String eventType() {
    return "owner-settlement.statement.approved.v1";
  }
}
