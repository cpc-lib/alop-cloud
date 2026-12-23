package com.company.alop.operations.api.enums;

/** OperationWorkOrder lifecycle states from operations STATE-MACHINE.md. */
public enum WorkOrderStatus {
  OPEN,
  ASSIGNED,
  IN_PROGRESS,
  WAITING_VERIFICATION,
  COMPLETED,
  CLOSED,
  CANCELLED
}
