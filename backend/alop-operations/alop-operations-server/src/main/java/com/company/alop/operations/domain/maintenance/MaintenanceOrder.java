package com.company.alop.operations.domain.maintenance;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.MaintenanceStatus;
import com.company.alop.operations.domain.model.OperationsErrors;
import com.company.alop.operations.domain.model.TimeWindow;
import java.time.Instant;

/** MaintenanceOrder aggregate root; maintenance cannot silently break an active lease. */
public class MaintenanceOrder {

  public long id;
  public long tenantId;
  public String maintenanceNo;
  public long resourceUnitId;
  public boolean emergency;
  public Instant plannedStart;
  public Instant plannedEnd;
  public MaintenanceStatus status;
  public String problem;
  public int version;

  public static MaintenanceOrder create(
      long id, long tenantId, String maintenanceNo, long resourceUnitId, boolean emergency,
      Instant plannedStart, Instant plannedEnd, String problem,
      boolean activeLeaseExists, boolean leaseImpactApproved) {
    if (id <= 0 || tenantId <= 0 || resourceUnitId <= 0) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    if (maintenanceNo == null || maintenanceNo.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    if (plannedStart != null || plannedEnd != null) {
      new TimeWindow(plannedStart, plannedEnd);
    }
    if (activeLeaseExists && !leaseImpactApproved) {
      throw new BusinessException(OperationsErrors.LEASE_PROTECTED);
    }
    MaintenanceOrder order = new MaintenanceOrder();
    order.id = id;
    order.tenantId = tenantId;
    order.maintenanceNo = maintenanceNo.trim();
    order.resourceUnitId = resourceUnitId;
    order.emergency = emergency;
    order.plannedStart = plannedStart;
    order.plannedEnd = plannedEnd;
    order.status = MaintenanceStatus.PLANNED;
    order.problem = problem;
    order.version = 0;
    return order;
  }

  public static MaintenanceOrder rehydrate(
      long id, long tenantId, String maintenanceNo, long resourceUnitId, boolean emergency,
      Instant plannedStart, Instant plannedEnd, MaintenanceStatus status, String problem, int version) {
    MaintenanceOrder order = new MaintenanceOrder();
    order.id = id;
    order.tenantId = tenantId;
    order.maintenanceNo = maintenanceNo;
    order.resourceUnitId = resourceUnitId;
    order.emergency = emergency;
    order.plannedStart = plannedStart;
    order.plannedEnd = plannedEnd;
    order.status = status;
    order.problem = problem;
    order.version = version;
    return order;
  }

  public void start() {
    if (status != MaintenanceStatus.PLANNED) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = MaintenanceStatus.IN_PROGRESS;
    this.version++;
  }

  public void complete() {
    if (status != MaintenanceStatus.IN_PROGRESS) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = MaintenanceStatus.COMPLETED;
    this.version++;
  }

  public void cancel() {
    if (status != MaintenanceStatus.PLANNED && status != MaintenanceStatus.IN_PROGRESS) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = MaintenanceStatus.CANCELLED;
    this.version++;
  }
}
