package com.company.alop.operations.api.event;

/** Canonical operations integration event types. */
public enum OperationsEventType {
  WORK_ORDER_CREATED("operations.work-order.created.v1", "OperationWorkOrder"),
  WORK_ORDER_ASSIGNED("operations.work-order.assigned.v1", "OperationWorkOrder"),
  WORK_ORDER_CLOSED("operations.work-order.closed.v1", "OperationWorkOrder"),
  WORK_ORDER_SLA_VIOLATED("operations.work-order.sla-violated.v1", "OperationWorkOrder"),
  RENOVATION_STARTED("operations.renovation.started.v1", "RenovationOrder"),
  RENOVATION_COMPLETED("operations.renovation.completed.v1", "RenovationOrder"),
  CONFLICT_TASK_CREATED("operations.conflict-task.created.v1", "ConflictTask");

  private final String wireName;
  private final String aggregateType;

  OperationsEventType(String wireName, String aggregateType) {
    this.wireName = wireName;
    this.aggregateType = aggregateType;
  }

  public String wireName() {
    return wireName;
  }

  public String aggregateType() {
    return aggregateType;
  }
}
