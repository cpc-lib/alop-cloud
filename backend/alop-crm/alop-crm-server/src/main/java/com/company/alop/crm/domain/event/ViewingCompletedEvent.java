package com.company.alop.crm.domain.event;

import java.time.Instant;

public record ViewingCompletedEvent(
    long viewingId, long tenantId, String viewingNo, long customerId, Long opportunityId,
    String intentionLevel, Instant occurredAt) implements DomainEvent {
  @Override public String eventType() { return "crm.viewing.completed.v1"; }
  @Override public String aggregateType() { return "Viewing"; }
  @Override public String aggregateId() { return Long.toString(viewingId); }
}
