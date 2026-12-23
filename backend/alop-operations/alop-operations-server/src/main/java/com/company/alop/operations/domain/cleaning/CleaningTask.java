package com.company.alop.operations.domain.cleaning;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.CleaningStatus;
import com.company.alop.operations.domain.model.OperationsErrors;
import java.time.Instant;
import java.util.Objects;

/** Cleaning task aggregate bound to a resource unit schedule. */
public class CleaningTask {

  public long id;
  public long tenantId;
  public String taskNo;
  public long resourceUnitId;
  public Instant scheduledAt;
  public CleaningStatus status;
  public Long assigneeId;
  public int version;

  public static CleaningTask create(
      long id, long tenantId, String taskNo, long resourceUnitId, Instant scheduledAt) {
    if (id <= 0 || tenantId <= 0 || resourceUnitId <= 0) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    if (taskNo == null || taskNo.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    Objects.requireNonNull(scheduledAt, "scheduledAt must not be null");
    CleaningTask task = new CleaningTask();
    task.id = id;
    task.tenantId = tenantId;
    task.taskNo = taskNo.trim();
    task.resourceUnitId = resourceUnitId;
    task.scheduledAt = scheduledAt;
    task.status = CleaningStatus.PLANNED;
    task.version = 0;
    return task;
  }

  public void assign(long assigneeId) {
    if (assigneeId <= 0) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    if (status != CleaningStatus.PLANNED && status != CleaningStatus.ASSIGNED) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.assigneeId = assigneeId;
    this.status = CleaningStatus.ASSIGNED;
    this.version++;
  }

  public void start() {
    if (status != CleaningStatus.ASSIGNED) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = CleaningStatus.IN_PROGRESS;
    this.version++;
  }

  public void complete() {
    if (status != CleaningStatus.IN_PROGRESS) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = CleaningStatus.COMPLETED;
    this.version++;
  }

  public void cancel() {
    if (status == CleaningStatus.COMPLETED || status == CleaningStatus.CANCELLED) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = CleaningStatus.CANCELLED;
    this.version++;
  }
}
