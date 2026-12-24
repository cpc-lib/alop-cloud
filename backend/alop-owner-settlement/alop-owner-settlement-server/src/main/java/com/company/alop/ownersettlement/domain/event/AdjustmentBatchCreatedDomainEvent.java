package com.company.alop.ownersettlement.domain.event;

import java.time.Instant;

public record AdjustmentBatchCreatedDomainEvent(
    String eventId,
    long tenantId,
    long adjustmentBatchId,
    long originalBatchId,
    long ownerId,
    String reason,
    Instant occurredAt) implements OwnerSettlementDomainEvent {

  @Override
  public String eventType() {
    return "owner-settlement.adjustment-batch.created.v1";
  }
}
