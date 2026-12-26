package cc.ivera.alop.operations.application.query;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.operations.api.dto.ComplaintDto;
import cc.ivera.alop.operations.api.dto.ConflictTaskDto;
import cc.ivera.alop.operations.api.dto.HandoverOperationDto;
import cc.ivera.alop.operations.api.dto.MaintenanceOrderDto;
import cc.ivera.alop.operations.api.dto.RenovationOrderDto;
import cc.ivera.alop.operations.api.dto.WorkOrderDto;
import cc.ivera.alop.operations.application.assembler.OperationsAssembler;
import cc.ivera.alop.operations.domain.customerissue.Complaint;
import cc.ivera.alop.operations.domain.model.OperationsErrors;
import cc.ivera.alop.operations.domain.repository.ComplaintRepository;
import cc.ivera.alop.operations.domain.repository.ConflictTaskRepository;
import cc.ivera.alop.operations.domain.repository.HandoverOperationRepository;
import cc.ivera.alop.operations.domain.repository.MaintenanceRepository;
import cc.ivera.alop.operations.domain.repository.RenovationRepository;
import cc.ivera.alop.operations.domain.repository.WorkOrderRepository;
import cc.ivera.alop.operations.domain.workorder.OperationWorkOrder;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Tenant-scoped operations read handler. */
public class OperationsQueryHandler {

  private final WorkOrderRepository workOrders;
  private final RenovationRepository renovations;
  private final MaintenanceRepository maintenances;
  private final ComplaintRepository complaints;
  private final HandoverOperationRepository handovers;
  private final ConflictTaskRepository conflictTasks;
  private final Clock clock;

  public OperationsQueryHandler(
      WorkOrderRepository workOrders,
      RenovationRepository renovations,
      MaintenanceRepository maintenances,
      ComplaintRepository complaints,
      HandoverOperationRepository handovers,
      ConflictTaskRepository conflictTasks,
      Clock clock) {
    this.workOrders = Objects.requireNonNull(workOrders, "workOrders must not be null");
    this.renovations = Objects.requireNonNull(renovations, "renovations must not be null");
    this.maintenances = Objects.requireNonNull(maintenances, "maintenances must not be null");
    this.complaints = Objects.requireNonNull(complaints, "complaints must not be null");
    this.handovers = Objects.requireNonNull(handovers, "handovers must not be null");
    this.conflictTasks = Objects.requireNonNull(conflictTasks, "conflictTasks must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public List<WorkOrderDto> listOpenWorkOrders(OperationsQueries.ListOpenWorkOrdersQuery query) {
    return workOrders.findOpenWorkOrders(query.tenantId()).stream()
        .map(OperationsAssembler::toDto).toList();
  }

  public Optional<WorkOrderDto> getWorkOrder(OperationsQueries.GetWorkOrderQuery query) {
    return workOrders.findWorkOrder(query.tenantId(), query.workOrderId())
        .map(OperationsAssembler::toDto);
  }

  public List<WorkOrderDto> listCustomerWorkOrders(OperationsQueries.ListCustomerWorkOrdersQuery query) {
    return workOrders.findByCustomer(query.tenantId(), query.customerId()).stream()
        .map(OperationsAssembler::toDto).toList();
  }

  public List<ComplaintDto> listCustomerComplaints(OperationsQueries.ListCustomerComplaintsQuery query) {
    return complaints.findComplaintsByCustomer(query.tenantId(), query.customerId()).stream()
        .map(OperationsAssembler::toDto).toList();
  }

  public RenovationOrderDto getRenovation(OperationsQueries.GetRenovationQuery query) {
    return renovations.findRenovation(query.tenantId(), query.renovationOrderId())
        .map(OperationsAssembler::toDto)
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
  }

  public MaintenanceOrderDto getMaintenance(OperationsQueries.GetMaintenanceQuery query) {
    return maintenances.findMaintenance(query.tenantId(), query.maintenanceOrderId())
        .map(OperationsAssembler::toDto)
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
  }

  public HandoverOperationDto getHandover(OperationsQueries.GetHandoverQuery query) {
    return handovers.findHandover(query.tenantId(), query.handoverId())
        .map(OperationsAssembler::toDto)
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
  }

  public List<ConflictTaskDto> listOpenConflictTasks(OperationsQueries.ListOpenConflictTasksQuery query) {
    return conflictTasks.findOpenByResource(query.tenantId(), query.resourceUnitId()).stream()
        .map(OperationsAssembler::toDto).toList();
  }

  public OperationsQueries.OperationsDashboardView dashboard(long tenantId) {
    List<OperationWorkOrder> open = workOrders.findOpenWorkOrders(tenantId);
    var now = clock.instant();
    int breached = (int) open.stream().filter(wo -> wo.isSlaBreached(now)).count();
    return new OperationsQueries.OperationsDashboardView(
        tenantId, open.size(), breached,
        open.stream().map(OperationsAssembler::toDto).toList(),
        List.of(), List.of(), List.of(), List.of(), List.of());
  }
}
