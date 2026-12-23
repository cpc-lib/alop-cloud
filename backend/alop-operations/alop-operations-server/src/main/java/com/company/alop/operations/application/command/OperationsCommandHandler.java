package com.company.alop.operations.application.command;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.dto.ComplaintDto;
import com.company.alop.operations.api.dto.ConflictTaskDto;
import com.company.alop.operations.api.dto.HandoverOperationDto;
import com.company.alop.operations.api.dto.MaintenanceOrderDto;
import com.company.alop.operations.api.dto.RenovationOrderDto;
import com.company.alop.operations.api.dto.SlaViolationDto;
import com.company.alop.operations.api.dto.WorkOrderDto;
import com.company.alop.operations.application.assembler.OperationsAssembler;
import com.company.alop.operations.domain.conflicttask.ConflictTask;
import com.company.alop.operations.domain.customerissue.Complaint;
import com.company.alop.operations.domain.event.ConflictTaskCreatedEvent;
import com.company.alop.operations.domain.event.DomainEvent;
import com.company.alop.operations.domain.event.RenovationCompletedEvent;
import com.company.alop.operations.domain.event.RenovationStartedEvent;
import com.company.alop.operations.domain.event.WorkOrderAssignedEvent;
import com.company.alop.operations.domain.event.WorkOrderClosedEvent;
import com.company.alop.operations.domain.event.WorkOrderCreatedEvent;
import com.company.alop.operations.domain.event.WorkOrderSlaViolatedEvent;
import com.company.alop.operations.domain.handoveroperation.HandoverOperation;
import com.company.alop.operations.domain.maintenance.MaintenanceOrder;
import com.company.alop.operations.domain.model.OperationsErrors;
import com.company.alop.operations.domain.model.TimeWindow;
import com.company.alop.operations.domain.renovation.RenovationOrder;
import com.company.alop.operations.domain.repository.ComplaintRepository;
import com.company.alop.operations.domain.repository.ConflictTaskRepository;
import com.company.alop.operations.domain.repository.HandoverOperationRepository;
import com.company.alop.operations.domain.repository.MaintenanceRepository;
import com.company.alop.operations.domain.repository.RenovationRepository;
import com.company.alop.operations.domain.repository.WorkOrderRepository;
import com.company.alop.operations.domain.service.OperationsDomainService;
import com.company.alop.operations.domain.workorder.OperationWorkOrder;
import com.company.alop.operations.domain.workorder.WorkOrderLog;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.LongSupplier;

/** Orchestrates operations write use cases with tenant checks and durable events. */
public class OperationsCommandHandler {

  private final OperationsDomainService domainService;
  private final WorkOrderRepository workOrders;
  private final RenovationRepository renovations;
  private final MaintenanceRepository maintenances;
  private final ComplaintRepository complaints;
  private final HandoverOperationRepository handovers;
  private final ConflictTaskRepository conflictTasks;
  private final OperationsEventPublisher publisher;
  private final LongSupplier ids;
  private final Clock clock;

  public OperationsCommandHandler(
      OperationsDomainService domainService,
      WorkOrderRepository workOrders,
      RenovationRepository renovations,
      MaintenanceRepository maintenances,
      ComplaintRepository complaints,
      HandoverOperationRepository handovers,
      ConflictTaskRepository conflictTasks,
      OperationsEventPublisher publisher,
      LongSupplier ids,
      Clock clock) {
    this.domainService = Objects.requireNonNull(domainService, "domainService must not be null");
    this.workOrders = Objects.requireNonNull(workOrders, "workOrders must not be null");
    this.renovations = Objects.requireNonNull(renovations, "renovations must not be null");
    this.maintenances = Objects.requireNonNull(maintenances, "maintenances must not be null");
    this.complaints = Objects.requireNonNull(complaints, "complaints must not be null");
    this.handovers = Objects.requireNonNull(handovers, "handovers must not be null");
    this.conflictTasks = Objects.requireNonNull(conflictTasks, "conflictTasks must not be null");
    this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
    this.ids = Objects.requireNonNull(ids, "ids must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public WorkOrderDto createWorkOrder(OperationsCommands.CreateWorkOrderCommand cmd) {
    Instant now = clock.instant();
    if (cmd.externalTicketId() != null && !cmd.externalTicketId().isBlank()
        && workOrders.findByExternalTicketId(cmd.tenantId(), cmd.externalTicketId().trim()).isPresent()) {
      throw new BusinessException(OperationsErrors.DUPLICATE_WORK_ORDER);
    }
    OperationWorkOrder wo = domainService.createWorkOrder(
        ids.getAsLong(), cmd.tenantId(), cmd.workOrderNo(), cmd.workOrderType(),
        cmd.resourceUnitId(), cmd.customerId(), cmd.agreementId(), cmd.externalTicketId(),
        cmd.priority(), cmd.slaDueAt(), cmd.description(), now);
    workOrders.save(wo);
    appendLog(wo, "create", null, wo.status.name(), cmd.operatorId(), "work order created", now);
    publisher.publish(List.of(new WorkOrderCreatedEvent(
        wo.id, wo.tenantId, wo.workOrderNo, wo.workOrderType.name(), wo.resourceUnitId,
        wo.customerId, wo.priority.name(), wo.slaDueAt, now)));
    return OperationsAssembler.toDto(wo);
  }

  public WorkOrderDto assignWorkOrder(OperationsCommands.AssignWorkOrderCommand cmd) {
    Instant now = clock.instant();
    OperationWorkOrder wo = requireWorkOrder(cmd.tenantId(), cmd.workOrderId());
    String from = wo.status.name();
    long previous = wo.assign(cmd.assigneeId(), now);
    workOrders.save(wo);
    appendLog(wo, "assign", from, wo.status.name(), cmd.operatorId(), "assigned", now);
    publisher.publish(List.of(new WorkOrderAssignedEvent(
        wo.id, wo.tenantId, cmd.assigneeId(), previous, now)));
    return OperationsAssembler.toDto(wo);
  }

  public WorkOrderDto transitionWorkOrder(OperationsCommands.TransitionWorkOrderCommand cmd) {
    Instant now = clock.instant();
    OperationWorkOrder wo = requireWorkOrder(cmd.tenantId(), cmd.workOrderId());
    String from = wo.status.name();
    String action = normalize(cmd.command());
    switch (action) {
      case "START" -> wo.start(now);
      case "SUBMITVERIFICATION", "SUBMIT_VERIFICATION" -> wo.submitVerification(now);
      case "VERIFY" -> wo.verify(now);
      case "CLOSE" -> wo.close(now);
      case "CANCEL" -> wo.cancel(now);
      default -> throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    workOrders.save(wo);
    appendLog(wo, action.toLowerCase(Locale.ROOT), from, wo.status.name(), cmd.operatorId(), null, now);
    List<DomainEvent> events = new ArrayList<>();
    if (wo.status == com.company.alop.operations.api.enums.WorkOrderStatus.CLOSED) {
      events.add(new WorkOrderClosedEvent(
          wo.id, wo.tenantId, wo.workOrderNo, wo.workOrderType.name(), wo.resourceUnitId,
          wo.customerId, now));
    }
    publisher.publish(events);
    return OperationsAssembler.toDto(wo);
  }

  public RenovationOrderDto createRenovation(OperationsCommands.CreateRenovationCommand cmd) {
    RenovationOrder renovation = domainService.createRenovation(
        ids.getAsLong(), cmd.tenantId(), cmd.renovationNo(), cmd.resourceUnitId(),
        cmd.startTime(), cmd.endTime(), cmd.reason());
    renovations.save(renovation);
    List<TimeWindow> leases = cmd.futureLeaseWindows() == null ? List.of()
        : cmd.futureLeaseWindows().stream()
            .map(w -> new TimeWindow(w.start(), w.end())).toList();
    List<TimeWindow> conflicts = domainService.detectRenovationConflicts(renovation, leases);
    if (!conflicts.isEmpty()) {
      TimeWindow conflict = conflicts.get(0);
      ConflictTask task = ConflictTask.create(
          ids.getAsLong(), cmd.tenantId(), "CT-" + renovation.renovationNo,
          renovation.resourceUnitId, "RENOVATION", renovation.id,
          conflict.start(), conflict.end());
      conflictTasks.save(task);
      publisher.publish(List.of(new ConflictTaskCreatedEvent(
          task.id, task.tenantId, task.taskNo, task.resourceUnitId, renovation.id,
          task.conflictStart, task.conflictEnd, clock.instant())));
    }
    return OperationsAssembler.toDto(renovation);
  }

  public RenovationOrderDto actRenovation(OperationsCommands.RenovationActionCommand cmd) {
    RenovationOrder renovation = renovations.findRenovation(cmd.tenantId(), cmd.renovationOrderId())
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
    Instant now = clock.instant();
    String action = normalize(cmd.action());
    switch (action) {
      case "SUBMIT" -> renovation.submit();
      case "APPROVE" -> renovation.approve();
      case "REJECT" -> renovation.reject();
      case "START" -> renovation.start();
      case "COMPLETE" -> renovation.complete();
      case "CANCEL" -> renovation.cancel();
      case "CANCELBEFORESTART", "CANCEL_BEFORE_START" -> renovation.cancelBeforeStart();
      default -> throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    renovations.save(renovation);
    List<DomainEvent> events = new ArrayList<>();
    if ("START".equals(action)) {
      events.add(new RenovationStartedEvent(renovation.id, renovation.tenantId,
          renovation.renovationNo, renovation.resourceUnitId, renovation.startTime,
          renovation.endTime, now));
    } else if ("COMPLETE".equals(action)) {
      events.add(new RenovationCompletedEvent(renovation.id, renovation.tenantId,
          renovation.renovationNo, renovation.resourceUnitId, now));
    }
    publisher.publish(events);
    return OperationsAssembler.toDto(renovation);
  }

  public MaintenanceOrderDto createMaintenance(OperationsCommands.CreateMaintenanceCommand cmd) {
    MaintenanceOrder order = domainService.createMaintenance(
        ids.getAsLong(), cmd.tenantId(), cmd.maintenanceNo(), cmd.resourceUnitId(),
        cmd.emergency(), cmd.plannedStart(), cmd.plannedEnd(), cmd.problem(),
        cmd.activeLeaseExists(), cmd.leaseImpactApproved());
    maintenances.save(order);
    return OperationsAssembler.toDto(order);
  }

  public MaintenanceOrderDto actMaintenance(OperationsCommands.MaintenanceActionCommand cmd) {
    MaintenanceOrder order = maintenances.findMaintenance(cmd.tenantId(), cmd.maintenanceOrderId())
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
    String action = normalize(cmd.action());
    switch (action) {
      case "START" -> order.start();
      case "COMPLETE" -> order.complete();
      case "CANCEL" -> order.cancel();
      default -> throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    maintenances.save(order);
    return OperationsAssembler.toDto(order);
  }

  public ComplaintDto createComplaint(OperationsCommands.CreateComplaintCommand cmd) {
    Instant now = clock.instant();
    Complaint complaint = Complaint.create(
        ids.getAsLong(), cmd.tenantId(), cmd.complaintNo(), cmd.customerId(),
        cmd.workOrderId(), cmd.category(), cmd.description(), now);
    complaints.save(complaint);
    return OperationsAssembler.toDto(complaint);
  }

  public ComplaintDto actComplaint(OperationsCommands.ComplaintActionCommand cmd) {
    Complaint complaint = complaints.findComplaint(cmd.tenantId(), cmd.complaintId())
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
    String action = normalize(cmd.action());
    switch (action) {
      case "START", "STARTPROCESSING", "START_PROCESSING" -> complaint.startProcessing();
      case "RESOLVE" -> complaint.resolve(cmd.resolution());
      case "CLOSE" -> complaint.close();
      default -> throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    complaints.save(complaint);
    return OperationsAssembler.toDto(complaint);
  }

  public HandoverOperationDto createHandover(OperationsCommands.CreateHandoverCommand cmd) {
    HandoverOperation handover = domainService.createHandover(
        ids.getAsLong(), cmd.tenantId(), cmd.handoverNo(), cmd.agreementId(),
        cmd.resourceUnitId(), cmd.handoverType(), cmd.fixedUtilityMode());
    handovers.save(handover);
    return OperationsAssembler.toDto(handover);
  }

  public HandoverOperationDto recordHandoverReading(OperationsCommands.RecordHandoverReadingCommand cmd) {
    HandoverOperation handover = requireHandover(cmd.tenantId(), cmd.handoverId());
    String type = normalize(cmd.utilityType());
    switch (type) {
      case "WATER" -> handover.recordWaterReading(cmd.reading(), cmd.evidenceFileId());
      case "ELECTRICITY", "ELECTRIC" -> handover.recordElectricityReading(cmd.reading(), cmd.evidenceFileId());
      default -> throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    handovers.save(handover);
    return OperationsAssembler.toDto(handover);
  }

  public HandoverOperationDto recordParkingHandover(OperationsCommands.RecordParkingHandoverCommand cmd) {
    HandoverOperation handover = requireHandover(cmd.tenantId(), cmd.handoverId());
    handover.recordParkingHandover(cmd.parkingSpaceNo(), cmd.vehiclePlateNo(), cmd.accessDeviceStatus());
    handovers.save(handover);
    return OperationsAssembler.toDto(handover);
  }

  public HandoverOperationDto actHandover(OperationsCommands.HandoverActionCommand cmd) {
    HandoverOperation handover = requireHandover(cmd.tenantId(), cmd.handoverId());
    String action = normalize(cmd.action());
    switch (action) {
      case "START" -> handover.start();
      case "SUBMITCONFIRM", "SUBMIT_CONFIRM" -> handover.submitConfirm();
      case "CONFIRM" -> handover.confirm();
      case "CANCEL" -> handover.cancel();
      case "CANCELBEFOREFINAL", "CANCEL_BEFORE_FINAL" -> handover.cancelBeforeFinal();
      case "UTILITYSETTLED", "UTILITY_SETTLED" -> handover.markUtilitySettled();
      default -> throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    handovers.save(handover);
    return OperationsAssembler.toDto(handover);
  }

  public ConflictTaskDto actConflictTask(OperationsCommands.ResolveConflictTaskCommand cmd) {
    ConflictTask task = conflictTasks.findConflictTask(cmd.tenantId(), cmd.taskId())
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
    String action = normalize(cmd.action());
    switch (action) {
      case "RESOLVE" -> task.resolve(cmd.resolution());
      case "DISMISS" -> task.dismiss(cmd.resolution());
      default -> throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    conflictTasks.save(task);
    return OperationsAssembler.toDto(task);
  }

  public List<SlaViolationDto> scanSla(OperationsCommands.ScanSlaCommand cmd) {
    Instant now = cmd.now() == null ? clock.instant() : cmd.now();
    List<SlaViolationDto> violations = new ArrayList<>();
    for (OperationWorkOrder wo : workOrders.findOpenWorkOrders(cmd.tenantId())) {
      var event = domainService.evaluateSla(wo, now);
      if (event.isPresent()) {
        WorkOrderSlaViolatedEvent e = event.get();
        publisher.publish(List.of(e));
        violations.add(new SlaViolationDto(
            e.workOrderId(), e.tenantId(), e.workOrderType(), e.assigneeUserId(),
            e.slaType(), e.triggerKey(), e.occurredAt()));
      }
    }
    return violations;
  }

  private OperationWorkOrder requireWorkOrder(long tenantId, long workOrderId) {
    return workOrders.findWorkOrder(tenantId, workOrderId)
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
  }

  private HandoverOperation requireHandover(long tenantId, long handoverId) {
    return handovers.findHandover(tenantId, handoverId)
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
  }

  private void appendLog(
      OperationWorkOrder wo, String action, String from, String to, Long operatorId,
      String remark, Instant now) {
    workOrders.appendLog(new WorkOrderLog(
        ids.getAsLong(), wo.tenantId, wo.id, action, from, to, operatorId, remark, now));
  }

  private static String normalize(String value) {
    return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
  }
}
