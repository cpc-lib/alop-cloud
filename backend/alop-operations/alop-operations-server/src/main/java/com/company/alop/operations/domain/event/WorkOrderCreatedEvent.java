package com.company.alop.operations.domain.event;

import java.time.Instant;

/** Raised when an operation work order is opened. */
public record WorkOrderCreatedEvent(
    long workOrderId,
    long tenantId,
    String workOrderNo,
    String workOrderType,
    Long resourceUnitId,
    Long customerId,
    String priority,
    Instant slaDueAt,
    Instant occurredAt) implements DomainEvent {

  @Override
  public String eventType() {
    return "operations.work-order.created.v1";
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
