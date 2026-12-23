package com.company.alop.operations.domain.inspection;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.InspectionStatus;
import com.company.alop.operations.domain.model.OperationsErrors;
import java.time.Instant;
import java.util.Objects;

/** Inspection task aggregate with recorded findings. */
public class InspectionTask {

  public long id;
  public long tenantId;
  public String inspectionNo;
  public long resourceUnitId;
  public String inspectionType;
  public Instant scheduledAt;
  public InspectionStatus status;
  public String findings;
  public int version;

  public static InspectionTask create(
      long id, long tenantId, String inspectionNo, long resourceUnitId,
      String inspectionType, Instant scheduledAt) {
    if (id <= 0 || tenantId <= 0 || resourceUnitId <= 0) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    if (inspectionNo == null || inspectionNo.isBlank()
        || inspectionType == null || inspectionType.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    Objects.requireNonNull(scheduledAt, "scheduledAt must not be null");
    InspectionTask task = new InspectionTask();
    task.id = id;
    task.tenantId = tenantId;
    task.inspectionNo = inspectionNo.trim();
    task.resourceUnitId = resourceUnitId;
    task.inspectionType = inspectionType.trim();
    task.scheduledAt = scheduledAt;
    task.status = InspectionStatus.PLANNED;
    task.version = 0;
    return task;
  }

  public void start() {
    if (status != InspectionStatus.PLANNED) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = InspectionStatus.IN_PROGRESS;
    this.version++;
  }

  public void complete(String findings) {
    if (status != InspectionStatus.IN_PROGRESS) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    if (findings == null || findings.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    this.findings = findings.trim();
    this.status = InspectionStatus.COMPLETED;
    this.version++;
  }

  public void cancel() {
    if (status != InspectionStatus.PLANNED) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = InspectionStatus.CANCELLED;
    this.version++;
  }
}
