package com.company.alop.ownersettlement.domain.event;

import java.time.Instant;

/** Base contract for domain events emitted within the Owner Settlement bounded context. */
public interface OwnerSettlementDomainEvent {
  String eventId();
  String eventType();
  long tenantId();
  Instant occurredAt();
}
