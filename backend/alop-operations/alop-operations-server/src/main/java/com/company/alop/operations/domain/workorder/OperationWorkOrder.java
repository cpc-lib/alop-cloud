package com.company.alop.operations.domain.workorder;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.WorkOrderPriority;
import com.company.alop.operations.api.enums.WorkOrderStatus;
import com.company.alop.operations.api.enums.WorkOrderType;
import com.company.alop.operations.domain.model.OperationsErrors;
import java.time.Instant;
import java.util.Objects;

/** OperationWorkOrder aggregate root with explicit command-driven transitions. */
public class OperationWorkOrder {

  public long id;
  public long tenantId;
  public String workOrderNo;
  public WorkOrderType workOrderType;
  public Long resourceUnitId;
  public Long customerId;
  public Long agreementId;
  public String externalTicketId;
  public WorkOrderPriority priority;
  public WorkOrderStatus status;
  public Long assigneeId;
  public Instant slaDueAt;
  public String description;
  public int version;
  public Instant createdAt;
  public Instant updatedAt;

  public static OperationWorkOrder create(
      long id, long tenantId, String workOrderNo, WorkOrderType type, Long resourceUnitId,
      Long customerId, Long agreementId, String externalTicketId, WorkOrderPriority priority,
      Instant slaDueAt, String description, Instant now) {
    if (id <= 0 || tenantId <= 0) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    if (workOrderNo == null || workOrderNo.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    if (type == null) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    Objects.requireNonNull(now, "now must not be null");
    OperationWorkOrder wo = new OperationWorkOrder();
    wo.id = id;
    wo.tenantId = tenantId;
    wo.workOrderNo = workOrderNo.trim();
    wo.workOrderType = type;
    wo.resourceUnitId = resourceUnitId;
    wo.customerId = customerId;
    wo.agreementId = agreementId;
    wo.externalTicketId = blankToNull(externalTicketId);
    wo.priority = priority == null ? WorkOrderPriority.MEDIUM : priority;
    wo.status = WorkOrderStatus.OPEN;
    wo.slaDueAt = slaDueAt;
    wo.description = description;
    wo.version = 0;
    wo.createdAt = now;
    wo.updatedAt = now;
    return wo;
  }

  public static OperationWorkOrder rehydrate(
      long id, long tenantId, String workOrderNo, WorkOrderType type, Long resourceUnitId,
      Long customerId, Long agreementId, String externalTicketId, WorkOrderPriority priority,
      WorkOrderStatus status, Long assigneeId, Instant slaDueAt, String description, int version,
      Instant createdAt, Instant updatedAt) {
    OperationWorkOrder wo = new OperationWorkOrder();
    wo.id = id;
    wo.tenantId = tenantId;
    wo.workOrderNo = workOrderNo;
    wo.workOrderType = type;
    wo.resourceUnitId = resourceUnitId;
    wo.customerId = customerId;
    wo.agreementId = agreementId;
    wo.externalTicketId = externalTicketId;
    wo.priority = priority;
    wo.status = status;
    wo.assigneeId = assigneeId;
    wo.slaDueAt = slaDueAt;
    wo.description = description;
    wo.version = version;
    wo.createdAt = createdAt;
    wo.updatedAt = updatedAt;
    return wo;
  }

  public long assign(long assigneeId, Instant now) {
    if (assigneeId <= 0) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    Long previous = this.assigneeId;
    transition(WorkOrderStatus.ASSIGNED, now);
    this.assigneeId = assigneeId;
    return previous == null ? 0L : previous;
  }

  public void start(Instant now) {
    transition(WorkOrderStatus.IN_PROGRESS, now);
  }

  public void submitVerification(Instant now) {
    transition(WorkOrderStatus.WAITING_VERIFICATION, now);
  }

  public void verify(Instant now) {
    transition(WorkOrderStatus.COMPLETED, now);
  }

  public void close(Instant now) {
    transition(WorkOrderStatus.CLOSED, now);
  }

  public void cancel(Instant now) {
    transition(WorkOrderStatus.CANCELLED, now);
  }

  public boolean isOpen() {
    return status != WorkOrderStatus.CLOSED && status != WorkOrderStatus.CANCELLED
        && status != WorkOrderStatus.COMPLETED;
  }

  public boolean isSlaBreached(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    return isOpen() && slaDueAt != null && now.isAfter(slaDueAt);
  }

  private void transition(WorkOrderStatus target, Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    this.status = WorkOrderStateMachine.transition(this.status, target);
    this.version++;
    this.updatedAt = now;
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
