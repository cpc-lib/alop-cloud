package com.company.alop.operations.domain.event;

import java.time.Instant;

/** Raised when a renovation completes and its schedule block can be released. */
public record RenovationCompletedEvent(
    long renovationOrderId,
    long tenantId,
    String renovationNo,
    long resourceUnitId,
    Instant occurredAt) implements DomainEvent {

  @Override
  public String eventType() {
    return "operations.renovation.completed.v1";
  }

  @Override
  public String aggregateType() {
    return "RenovationOrder";
  }

  @Override
  public String aggregateId() {
    return Long.toString(renovationOrderId);
  }
}
