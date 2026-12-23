package com.company.alop.operations.domain.event;

import java.time.Instant;

/** Raised when an approved renovation starts on a resource unit. */
public record RenovationStartedEvent(
    long renovationOrderId,
    long tenantId,
    String renovationNo,
    long resourceUnitId,
    Instant startTime,
    Instant endTime,
    Instant occurredAt) implements DomainEvent {

  @Override
  public String eventType() {
    return "operations.renovation.started.v1";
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
