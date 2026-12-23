package com.company.alop.operations.domain.workorder;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.WorkOrderStatus;
import com.company.alop.operations.domain.model.OperationsErrors;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Frozen OperationWorkOrder state machine from operations STATE-MACHINE.md. */
public final class WorkOrderStateMachine {

  private static final Map<WorkOrderStatus, Set<WorkOrderStatus>> ALLOWED =
      new EnumMap<>(WorkOrderStatus.class);

  static {
    ALLOWED.put(WorkOrderStatus.OPEN, EnumSet.of(WorkOrderStatus.ASSIGNED, WorkOrderStatus.CANCELLED));
    ALLOWED.put(WorkOrderStatus.ASSIGNED, EnumSet.of(WorkOrderStatus.IN_PROGRESS, WorkOrderStatus.CANCELLED));
    ALLOWED.put(WorkOrderStatus.IN_PROGRESS, EnumSet.of(WorkOrderStatus.WAITING_VERIFICATION));
    ALLOWED.put(WorkOrderStatus.WAITING_VERIFICATION, EnumSet.of(WorkOrderStatus.COMPLETED));
    ALLOWED.put(WorkOrderStatus.COMPLETED, EnumSet.of(WorkOrderStatus.CLOSED));
    ALLOWED.put(WorkOrderStatus.CLOSED, EnumSet.noneOf(WorkOrderStatus.class));
    ALLOWED.put(WorkOrderStatus.CANCELLED, EnumSet.noneOf(WorkOrderStatus.class));
  }

  private WorkOrderStateMachine() {}

  public static boolean canTransition(WorkOrderStatus current, WorkOrderStatus target) {
    if (current == null || target == null) {
      return false;
    }
    return ALLOWED.getOrDefault(current, EnumSet.noneOf(WorkOrderStatus.class)).contains(target);
  }

  public static WorkOrderStatus transition(WorkOrderStatus current, WorkOrderStatus target) {
    if (!canTransition(current, target)) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    return target;
  }

  public static Set<WorkOrderStatus> nextStates(WorkOrderStatus current) {
    if (current == null) {
      return Set.of();
    }
    return Set.copyOf(ALLOWED.getOrDefault(current, EnumSet.noneOf(WorkOrderStatus.class)));
  }
}
