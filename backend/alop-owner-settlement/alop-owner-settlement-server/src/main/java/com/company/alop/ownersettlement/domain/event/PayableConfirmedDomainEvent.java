package com.company.alop.ownersettlement.domain.event;

import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;
import java.time.Instant;

public record PayableConfirmedDomainEvent(
    String eventId,
    long tenantId,
    long statementId,
    long apPayableId,
    OwnerPayableStatus payableStatus,
    Instant occurredAt) implements OwnerSettlementDomainEvent {

  @Override
  public String eventType() {
    return "owner-settlement.payable.confirmed.v1";
  }
}
