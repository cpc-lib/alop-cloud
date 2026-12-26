package cc.ivera.alop.ownersettlement.domain.event;

import cc.ivera.alop.ownersettlement.api.enums.OwnerPayableStatus;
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
