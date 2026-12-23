package com.company.alop.operations.domain.event;

import java.time.Instant;

/** SLA violation fact matching {@code operations.work-order.sla-violated.v1} schema. */
public record WorkOrderSlaViolatedEvent(
    long workOrderId,
    long tenantId,
    String workOrderType,
    Long assigneeUserId,
    String slaType,
    String triggerKey,
    Instant occurredAt) implements DomainEvent {

  @Override
  public String eventType() {
    return "operations.work-order.sla-violated.v1";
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
