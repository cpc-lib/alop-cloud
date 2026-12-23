package com.company.alop.operations.domain.sla;

import com.company.alop.operations.api.enums.WorkOrderStatus;
import com.company.alop.operations.domain.event.WorkOrderSlaViolatedEvent;
import com.company.alop.operations.domain.workorder.OperationWorkOrder;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Evaluates work-order SLA deadlines and produces idempotent trigger keys. */
public final class SlaEvaluator {

  private SlaEvaluator() {}

  public static Optional<WorkOrderSlaViolatedEvent> evaluate(OperationWorkOrder workOrder, Instant now) {
    Objects.requireNonNull(workOrder, "workOrder must not be null");
    Objects.requireNonNull(now, "now must not be null");
    if (!workOrder.isSlaBreached(now)) {
      return Optional.empty();
    }
    String triggerKey = workOrder.id + ":SLA_DUE:" + workOrder.slaDueAt;
    return Optional.of(new WorkOrderSlaViolatedEvent(
        workOrder.id, workOrder.tenantId, workOrder.workOrderType.name(), workOrder.assigneeId,
        "RESOLUTION_DUE", triggerKey, now));
  }

  public static boolean terminal(WorkOrderStatus status) {
    return status == WorkOrderStatus.CLOSED || status == WorkOrderStatus.CANCELLED;
  }
}
