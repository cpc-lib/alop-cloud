package com.company.alop.operations.domain.event;

import java.time.Instant;

/** Raised when a work order changes assignee. */
public record WorkOrderAssignedEvent(
    long workOrderId,
    long tenantId,
    long assigneeId,
    long previousAssigneeId,
    Instant occurredAt) implements DomainEvent {

  @Override
  public String eventType() {
    return "operations.work-order.assigned.v1";
  }

  @Override
  public String aggregateType() {
    return "OperationWorkOrder";
  }

  @Override
  public String aggregateId() {
    return Long.toString(workOrderId);
  }
}
