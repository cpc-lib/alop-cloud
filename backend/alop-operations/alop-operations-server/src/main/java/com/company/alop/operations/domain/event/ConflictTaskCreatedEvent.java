package com.company.alop.operations.domain.event;

import java.time.Instant;

/** Raised when a renovation overlaps a future lease and requires resolution. */
public record ConflictTaskCreatedEvent(
    long conflictTaskId,
    long tenantId,
    String taskNo,
    long resourceUnitId,
    long renovationOrderId,
    Instant conflictStart,
    Instant conflictEnd,
    Instant occurredAt) implements DomainEvent {

  @Override
  public String eventType() {
    return "operations.conflict-task.created.v1";
  }

  @Override
  public String aggregateType() {
    return "ConflictTask";
  }

  @Override
  public String aggregateId() {
    return Long.toString(conflictTaskId);
  }
}
