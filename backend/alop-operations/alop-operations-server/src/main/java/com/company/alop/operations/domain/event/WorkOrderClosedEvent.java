package com.company.alop.operations.domain.event;

import java.time.Instant;

/** Raised when a work order completes verification and closure. */
public record WorkOrderClosedEvent(
    long workOrderId,
    long tenantId,
    String workOrderNo,
    String workOrderType,
    Long resourceUnitId,
    Long customerId,
    Instant occurredAt) implements DomainEvent {

  @Override
  public String eventType() {
    return "operations.work-order.closed.v1";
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
