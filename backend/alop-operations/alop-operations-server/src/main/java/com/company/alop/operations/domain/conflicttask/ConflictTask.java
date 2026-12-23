package com.company.alop.operations.domain.conflicttask;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.ConflictTaskStatus;
import com.company.alop.operations.domain.model.OperationsErrors;
import com.company.alop.operations.domain.model.TimeWindow;
import java.time.Instant;

/** Persistent task created when a renovation overlaps a future lease. */
public class ConflictTask {

  public long id;
  public long tenantId;
  public String taskNo;
  public long resourceUnitId;
  public String sourceType;
  public long sourceId;
  public Instant conflictStart;
  public Instant conflictEnd;
  public ConflictTaskStatus status;
  public String resolution;
  public int version;

  public static ConflictTask create(
      long id, long tenantId, String taskNo, long resourceUnitId, String sourceType,
      long sourceId, Instant conflictStart, Instant conflictEnd) {
    if (id <= 0 || tenantId <= 0 || resourceUnitId <= 0 || sourceId <= 0) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    if (taskNo == null || taskNo.isBlank() || sourceType == null || sourceType.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    new TimeWindow(conflictStart, conflictEnd);
    ConflictTask task = new ConflictTask();
    task.id = id;
    task.tenantId = tenantId;
    task.taskNo = taskNo.trim();
    task.resourceUnitId = resourceUnitId;
    task.sourceType = sourceType.trim().toUpperCase();
    task.sourceId = sourceId;
    task.conflictStart = conflictStart;
    task.conflictEnd = conflictEnd;
    task.status = ConflictTaskStatus.OPEN;
    task.version = 0;
    return task;
  }

  public static ConflictTask rehydrate(
      long id, long tenantId, String taskNo, long resourceUnitId, String sourceType,
      long sourceId, Instant conflictStart, Instant conflictEnd, ConflictTaskStatus status,
      String resolution, int version) {
    ConflictTask task = new ConflictTask();
    task.id = id;
    task.tenantId = tenantId;
    task.taskNo = taskNo;
    task.resourceUnitId = resourceUnitId;
    task.sourceType = sourceType;
    task.sourceId = sourceId;
    task.conflictStart = conflictStart;
    task.conflictEnd = conflictEnd;
    task.status = status;
    task.resolution = resolution;
    task.version = version;
    return task;
  }

  public void resolve(String resolution) {
    if (status != ConflictTaskStatus.OPEN) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    if (resolution == null || resolution.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    this.resolution = resolution.trim();
    this.status = ConflictTaskStatus.RESOLVED;
    this.version++;
  }

  public void dismiss(String reason) {
    if (status != ConflictTaskStatus.OPEN) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    if (reason == null || reason.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    this.resolution = reason.trim();
    this.status = ConflictTaskStatus.DISMISSED;
    this.version++;
  }

  public TimeWindow window() {
    return new TimeWindow(conflictStart, conflictEnd);
  }
}
