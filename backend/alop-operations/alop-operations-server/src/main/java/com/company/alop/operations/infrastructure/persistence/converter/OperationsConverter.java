package com.company.alop.operations.infrastructure.persistence.converter;

import com.company.alop.operations.api.enums.ComplaintStatus;
import com.company.alop.operations.api.enums.ConflictTaskStatus;
import com.company.alop.operations.api.enums.HandoverStatus;
import com.company.alop.operations.api.enums.HandoverType;
import com.company.alop.operations.api.enums.MaintenanceStatus;
import com.company.alop.operations.api.enums.RenovationStatus;
import com.company.alop.operations.api.enums.WorkOrderPriority;
import com.company.alop.operations.api.enums.WorkOrderStatus;
import com.company.alop.operations.api.enums.WorkOrderType;
import com.company.alop.operations.domain.conflicttask.ConflictTask;
import com.company.alop.operations.domain.customerissue.Complaint;
import com.company.alop.operations.domain.handoveroperation.HandoverOperation;
import com.company.alop.operations.domain.maintenance.MaintenanceOrder;
import com.company.alop.operations.domain.renovation.RenovationOrder;
import com.company.alop.operations.domain.workorder.OperationWorkOrder;
import com.company.alop.operations.domain.workorder.WorkOrderLog;
import com.company.alop.operations.infrastructure.persistence.entity.ComplaintEntity;
import com.company.alop.operations.infrastructure.persistence.entity.ConflictTaskEntity;
import com.company.alop.operations.infrastructure.persistence.entity.HandoverEvidenceEntity;
import com.company.alop.operations.infrastructure.persistence.entity.HandoverOperationEntity;
import com.company.alop.operations.infrastructure.persistence.entity.MaintenanceOrderEntity;
import com.company.alop.operations.infrastructure.persistence.entity.RenovationOrderEntity;
import com.company.alop.operations.infrastructure.persistence.entity.WorkOrderEntity;
import com.company.alop.operations.infrastructure.persistence.entity.WorkOrderLogEntity;
import java.util.List;

/** Converts operations aggregates and persistence entities. */
public final class OperationsConverter {

  private OperationsConverter() {}

  public static WorkOrderEntity toEntity(OperationWorkOrder wo) {
    WorkOrderEntity e = new WorkOrderEntity();
    e.id = wo.id;
    e.tenantId = wo.tenantId;
    e.workOrderNo = wo.workOrderNo;
    e.workOrderType = wo.workOrderType.name();
    e.resourceUnitId = wo.resourceUnitId;
    e.customerId = wo.customerId;
    e.agreementId = wo.agreementId;
    e.externalTicketId = wo.externalTicketId;
    e.priority = wo.priority.name();
    e.status = wo.status.name();
    e.assigneeId = wo.assigneeId;
    e.slaDueAt = wo.slaDueAt;
    e.description = wo.description;
    e.version = wo.version;
    e.createdAt = wo.createdAt;
    e.updatedAt = wo.updatedAt;
    return e;
  }

  public static OperationWorkOrder toDomain(WorkOrderEntity e) {
    return OperationWorkOrder.rehydrate(
        e.id, e.tenantId, e.workOrderNo, WorkOrderType.valueOf(e.workOrderType),
        e.resourceUnitId, e.customerId, e.agreementId, e.externalTicketId,
        WorkOrderPriority.valueOf(e.priority), WorkOrderStatus.valueOf(e.status), e.assigneeId,
        e.slaDueAt, e.description, e.version, e.createdAt, e.updatedAt);
  }

  public static WorkOrderLog toDomain(WorkOrderLogEntity e) {
    return new WorkOrderLog(e.id, e.tenantId, e.workOrderId, e.action, e.fromStatus,
        e.toStatus, e.operatorId, e.remark, e.occurredAt);
  }

  public static RenovationOrderEntity toEntity(RenovationOrder r) {
    RenovationOrderEntity e = new RenovationOrderEntity();
    e.id = r.id;
    e.tenantId = r.tenantId;
    e.renovationNo = r.renovationNo;
    e.resourceUnitId = r.resourceUnitId;
    e.startTime = r.startTime;
    e.endTime = r.endTime;
    e.status = r.status.name();
    e.reason = r.reason;
    e.version = r.version;
    return e;
  }

  public static RenovationOrder toDomain(RenovationOrderEntity e) {
    return RenovationOrder.rehydrate(e.id, e.tenantId, e.renovationNo, e.resourceUnitId,
        e.startTime, e.endTime, RenovationStatus.valueOf(e.status), e.reason, e.version);
  }

  public static MaintenanceOrderEntity toEntity(MaintenanceOrder m) {
    MaintenanceOrderEntity e = new MaintenanceOrderEntity();
    e.id = m.id;
    e.tenantId = m.tenantId;
    e.maintenanceNo = m.maintenanceNo;
    e.resourceUnitId = m.resourceUnitId;
    e.emergency = m.emergency;
    e.plannedStart = m.plannedStart;
    e.plannedEnd = m.plannedEnd;
    e.status = m.status.name();
    e.problem = m.problem;
    e.version = m.version;
    return e;
  }

  public static MaintenanceOrder toDomain(MaintenanceOrderEntity e) {
    return MaintenanceOrder.rehydrate(e.id, e.tenantId, e.maintenanceNo, e.resourceUnitId,
        e.emergency, e.plannedStart, e.plannedEnd, MaintenanceStatus.valueOf(e.status),
        e.problem, e.version);
  }

  public static ComplaintEntity toEntity(Complaint c) {
    ComplaintEntity e = new ComplaintEntity();
    e.id = c.id;
    e.tenantId = c.tenantId;
    e.complaintNo = c.complaintNo;
    e.customerId = c.customerId;
    e.workOrderId = c.workOrderId;
    e.category = c.category;
    e.description = c.description;
    e.status = c.status.name();
    e.resolution = c.resolution;
    e.version = c.version;
    e.createdAt = c.createdAt;
    return e;
  }

  public static Complaint toDomain(ComplaintEntity e) {
    return Complaint.rehydrate(e.id, e.tenantId, e.complaintNo, e.customerId, e.workOrderId,
        e.category, e.description, ComplaintStatus.valueOf(e.status), e.resolution,
        e.version, e.createdAt);
  }

  public static ConflictTaskEntity toEntity(ConflictTask t) {
    ConflictTaskEntity e = new ConflictTaskEntity();
    e.id = t.id;
    e.tenantId = t.tenantId;
    e.taskNo = t.taskNo;
    e.resourceUnitId = t.resourceUnitId;
    e.sourceType = t.sourceType;
    e.sourceId = t.sourceId;
    e.conflictStart = t.conflictStart;
    e.conflictEnd = t.conflictEnd;
    e.status = t.status.name();
    e.resolution = t.resolution;
    e.version = t.version;
    return e;
  }

  public static ConflictTask toDomain(ConflictTaskEntity e) {
    return ConflictTask.rehydrate(e.id, e.tenantId, e.taskNo, e.resourceUnitId, e.sourceType,
        e.sourceId, e.conflictStart, e.conflictEnd, ConflictTaskStatus.valueOf(e.status),
        e.resolution, e.version);
  }

  public static HandoverOperationEntity toEntity(HandoverOperation h) {
    HandoverOperationEntity e = new HandoverOperationEntity();
    e.id = h.id;
    e.tenantId = h.tenantId;
    e.handoverNo = h.handoverNo;
    e.agreementId = h.agreementId;
    e.resourceUnitId = h.resourceUnitId;
    e.handoverType = h.handoverType.name();
    e.status = h.status.name();
    e.waterReading = h.waterReading;
    e.electricityReading = h.electricityReading;
    e.utilitySettled = h.utilitySettled;
    e.fixedUtilityMode = h.fixedUtilityMode;
    e.parkingSpaceNo = h.parkingSpaceNo;
    e.vehiclePlateNo = h.vehiclePlateNo;
    e.accessDeviceStatus = h.accessDeviceStatus;
    e.version = h.version;
    return e;
  }

  public static HandoverOperation toDomain(
      HandoverOperationEntity e, List<HandoverEvidenceEntity> evidenceRows) {
    List<HandoverOperation.Evidence> evidence = evidenceRows == null ? List.of()
        : evidenceRows.stream()
            .map(row -> new HandoverOperation.Evidence(
                row.evidenceType, row.evidenceValue, row.fileId))
            .toList();
    return HandoverOperation.rehydrate(e.id, e.tenantId, e.handoverNo, e.agreementId,
        e.resourceUnitId, HandoverType.valueOf(e.handoverType), HandoverStatus.valueOf(e.status),
        e.waterReading, e.electricityReading, e.utilitySettled, e.fixedUtilityMode,
        e.parkingSpaceNo, e.vehiclePlateNo, e.accessDeviceStatus, e.version, evidence);
  }
}
