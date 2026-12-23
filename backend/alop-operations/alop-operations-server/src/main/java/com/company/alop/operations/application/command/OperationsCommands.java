package com.company.alop.operations.application.command;

import com.company.alop.operations.api.enums.HandoverType;
import com.company.alop.operations.api.enums.WorkOrderPriority;
import com.company.alop.operations.api.enums.WorkOrderType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Write-side command contracts for operations use cases. */
public final class OperationsCommands {

  private OperationsCommands() {}

  public record CreateWorkOrderCommand(
      long tenantId, String workOrderNo, WorkOrderType workOrderType, Long resourceUnitId,
      Long customerId, Long agreementId, String externalTicketId, WorkOrderPriority priority,
      Instant slaDueAt, String description, Long operatorId) {}

  public record AssignWorkOrderCommand(
      long tenantId, long workOrderId, long assigneeId, Long operatorId) {}

  public record TransitionWorkOrderCommand(
      long tenantId, long workOrderId, String command, Long operatorId) {}

  public record CreateRenovationCommand(
      long tenantId, String renovationNo, long resourceUnitId, Instant startTime, Instant endTime,
      String reason, List<TimeWindowCommand> futureLeaseWindows, Long operatorId) {

    public record TimeWindowCommand(Instant start, Instant end) {}
  }

  public record RenovationActionCommand(
      long tenantId, long renovationOrderId, String action, Long operatorId) {}

  public record CreateMaintenanceCommand(
      long tenantId, String maintenanceNo, long resourceUnitId, boolean emergency,
      Instant plannedStart, Instant plannedEnd, String problem,
      boolean activeLeaseExists, boolean leaseImpactApproved) {}

  public record MaintenanceActionCommand(
      long tenantId, long maintenanceOrderId, String action) {}

  public record CreateComplaintCommand(
      long tenantId, String complaintNo, long customerId, Long workOrderId,
      String category, String description) {}

  public record ComplaintActionCommand(
      long tenantId, long complaintId, String action, String resolution) {}

  public record CreateHandoverCommand(
      long tenantId, String handoverNo, long agreementId, long resourceUnitId,
      HandoverType handoverType, boolean fixedUtilityMode) {}

  public record RecordHandoverReadingCommand(
      long tenantId, long handoverId, String utilityType, BigDecimal reading, Long evidenceFileId) {}

  public record RecordParkingHandoverCommand(
      long tenantId, long handoverId, String parkingSpaceNo, String vehiclePlateNo,
      String accessDeviceStatus) {}

  public record HandoverActionCommand(
      long tenantId, long handoverId, String action) {}

  public record ResolveConflictTaskCommand(
      long tenantId, long taskId, String action, String resolution) {}

  public record ScanSlaCommand(long tenantId, Instant now) {}
}
