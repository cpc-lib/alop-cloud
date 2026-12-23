package com.company.alop.operations.application.assembler;

import com.company.alop.operations.api.dto.ComplaintDto;
import com.company.alop.operations.api.dto.ConflictTaskDto;
import com.company.alop.operations.api.dto.HandoverOperationDto;
import com.company.alop.operations.api.dto.MaintenanceOrderDto;
import com.company.alop.operations.api.dto.RenovationOrderDto;
import com.company.alop.operations.api.dto.WorkOrderDto;
import com.company.alop.operations.domain.conflicttask.ConflictTask;
import com.company.alop.operations.domain.customerissue.Complaint;
import com.company.alop.operations.domain.handoveroperation.HandoverOperation;
import com.company.alop.operations.domain.maintenance.MaintenanceOrder;
import com.company.alop.operations.domain.renovation.RenovationOrder;
import com.company.alop.operations.domain.workorder.OperationWorkOrder;

/** Maps operations aggregates to published DTOs. */
public final class OperationsAssembler {

  private OperationsAssembler() {}

  public static WorkOrderDto toDto(OperationWorkOrder wo) {
    return new WorkOrderDto(
        wo.id, wo.tenantId, wo.workOrderNo, wo.workOrderType, wo.resourceUnitId, wo.customerId,
        wo.agreementId, wo.externalTicketId, wo.priority, wo.status, wo.assigneeId, wo.slaDueAt,
        wo.description, wo.version, wo.createdAt, wo.updatedAt);
  }

  public static RenovationOrderDto toDto(RenovationOrder r) {
    return new RenovationOrderDto(
        r.id, r.tenantId, r.renovationNo, r.resourceUnitId, r.startTime, r.endTime,
        r.status, r.reason, r.version);
  }

  public static MaintenanceOrderDto toDto(MaintenanceOrder m) {
    return new MaintenanceOrderDto(
        m.id, m.tenantId, m.maintenanceNo, m.resourceUnitId, m.emergency, m.plannedStart,
        m.plannedEnd, m.status, m.problem, m.version);
  }

  public static ComplaintDto toDto(Complaint c) {
    return new ComplaintDto(
        c.id, c.tenantId, c.complaintNo, c.customerId, c.workOrderId, c.category,
        c.description, c.status, c.resolution, c.version, c.createdAt);
  }

  public static ConflictTaskDto toDto(ConflictTask t) {
    return new ConflictTaskDto(
        t.id, t.tenantId, t.taskNo, t.resourceUnitId, t.sourceType, t.sourceId,
        t.conflictStart, t.conflictEnd, t.status, t.resolution, t.version);
  }

  public static HandoverOperationDto toDto(HandoverOperation h) {
    return new HandoverOperationDto(
        h.id, h.tenantId, h.handoverNo, h.agreementId, h.resourceUnitId, h.handoverType,
        h.status, h.waterReading, h.electricityReading, h.utilitySettled, h.fixedUtilityMode,
        h.parkingSpaceNo, h.vehiclePlateNo, h.accessDeviceStatus, h.version,
        h.evidence.stream()
            .map(e -> new HandoverOperationDto.Evidence(e.type(), e.value(), e.fileId()))
            .toList());
  }
}
