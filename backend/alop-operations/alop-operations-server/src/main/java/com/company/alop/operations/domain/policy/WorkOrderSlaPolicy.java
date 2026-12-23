package com.company.alop.operations.domain.policy;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.WorkOrderPriority;
import com.company.alop.operations.domain.model.OperationsErrors;
import com.company.alop.operations.domain.sla.SlaPolicy;
import java.time.Instant;
import java.util.Objects;

/** Computes SLA due timestamps and validates SLA deadlines. */
public final class WorkOrderSlaPolicy {

  private WorkOrderSlaPolicy() {}

  public static Instant dueAt(WorkOrderPriority priority, Instant createdAt) {
    Objects.requireNonNull(createdAt, "createdAt must not be null");
    SlaPolicy policy = SlaPolicy.defaultFor(priority);
    return createdAt.plus(policy.resolutionTime());
  }

  public static void validateDeadline(Instant createdAt, Instant slaDueAt) {
    if (slaDueAt == null) {
      return;
    }
    if (createdAt != null && slaDueAt.isBefore(createdAt)) {
      throw new BusinessException(OperationsErrors.SLA_POLICY_INVALID);
    }
  }
}
