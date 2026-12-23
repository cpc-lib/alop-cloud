package com.company.alop.operations.support;

import com.company.alop.operations.domain.conflicttask.ConflictTask;
import com.company.alop.operations.domain.customerissue.Complaint;
import com.company.alop.operations.domain.handoveroperation.HandoverOperation;
import com.company.alop.operations.domain.maintenance.MaintenanceOrder;
import com.company.alop.operations.domain.renovation.RenovationOrder;
import com.company.alop.operations.domain.repository.ComplaintRepository;
import com.company.alop.operations.domain.repository.ConflictTaskRepository;
import com.company.alop.operations.domain.repository.HandoverOperationRepository;
import com.company.alop.operations.domain.repository.MaintenanceRepository;
import com.company.alop.operations.domain.repository.RenovationRepository;
import com.company.alop.operations.domain.repository.WorkOrderRepository;
import com.company.alop.operations.domain.workorder.OperationWorkOrder;
import com.company.alop.operations.domain.workorder.WorkOrderLog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Shared in-memory repository fixture for operations tests. */
public class InMemoryOperationsRepository implements WorkOrderRepository, RenovationRepository,
    MaintenanceRepository, ComplaintRepository, HandoverOperationRepository, ConflictTaskRepository {

  public final Map<String, OperationWorkOrder> workOrders = new HashMap<>();
  public final List<WorkOrderLog> logs = new ArrayList<>();
  public final Map<String, RenovationOrder> renovations = new HashMap<>();
  public final Map<String, MaintenanceOrder> maintenances = new HashMap<>();
  public final Map<String, Complaint> complaints = new HashMap<>();
  public final Map<String, HandoverOperation> handovers = new HashMap<>();
  public final Map<String, ConflictTask> conflictTasks = new HashMap<>();

  private static String key(long tenantId, long id) {
    return tenantId + ":" + id;
  }

  @Override
  public Optional<OperationWorkOrder> findWorkOrder(long tenantId, long workOrderId) {
    return Optional.ofNullable(workOrders.get(key(tenantId, workOrderId)));
  }

  @Override
  public Optional<OperationWorkOrder> findByExternalTicketId(long tenantId, String externalTicketId) {
    return workOrders.values().stream()
        .filter(wo -> wo.tenantId == tenantId && externalTicketId.equals(wo.externalTicketId))
        .findFirst();
  }

  @Override
  public List<OperationWorkOrder> findOpenWorkOrders(long tenantId) {
    return workOrders.values().stream()
        .filter(wo -> wo.tenantId == tenantId && wo.isOpen()).toList();
  }

  @Override
  public List<OperationWorkOrder> findByCustomer(long tenantId, long customerId) {
    return workOrders.values().stream()
        .filter(wo -> wo.tenantId == tenantId && wo.customerId != null && wo.customerId == customerId)
        .toList();
  }

  @Override
  public void save(OperationWorkOrder workOrder) {
    workOrders.put(key(workOrder.tenantId, workOrder.id), workOrder);
  }

  @Override
  public void appendLog(WorkOrderLog log) {
    logs.add(log);
  }

  @Override
  public List<WorkOrderLog> findLogs(long tenantId, long workOrderId) {
    return logs.stream()
        .filter(l -> l.tenantId() == tenantId && l.workOrderId() == workOrderId).toList();
  }

  @Override
  public Optional<RenovationOrder> findRenovation(long tenantId, long renovationOrderId) {
    return Optional.ofNullable(renovations.get(key(tenantId, renovationOrderId)));
  }

  @Override
  public List<RenovationOrder> findByResource(long tenantId, long resourceUnitId) {
    return renovations.values().stream()
        .filter(r -> r.tenantId == tenantId && r.resourceUnitId == resourceUnitId).toList();
  }

  @Override
  public void save(RenovationOrder renovationOrder) {
    renovations.put(key(renovationOrder.tenantId, renovationOrder.id), renovationOrder);
  }

  @Override
  public Optional<MaintenanceOrder> findMaintenance(long tenantId, long maintenanceOrderId) {
    return Optional.ofNullable(maintenances.get(key(tenantId, maintenanceOrderId)));
  }

  @Override
  public void save(MaintenanceOrder maintenanceOrder) {
    maintenances.put(key(maintenanceOrder.tenantId, maintenanceOrder.id), maintenanceOrder);
  }

  @Override
  public Optional<Complaint> findComplaint(long tenantId, long complaintId) {
    return Optional.ofNullable(complaints.get(key(tenantId, complaintId)));
  }

  @Override
  public List<Complaint> findComplaintsByCustomer(long tenantId, long customerId) {
    return complaints.values().stream()
        .filter(c -> c.tenantId == tenantId && c.customerId == customerId).toList();
  }

  @Override
  public void save(Complaint complaint) {
    complaints.put(key(complaint.tenantId, complaint.id), complaint);
  }

  @Override
  public Optional<HandoverOperation> findHandover(long tenantId, long handoverId) {
    return Optional.ofNullable(handovers.get(key(tenantId, handoverId)));
  }

  @Override
  public void save(HandoverOperation handover) {
    handovers.put(key(handover.tenantId, handover.id), handover);
  }

  @Override
  public Optional<ConflictTask> findConflictTask(long tenantId, long taskId) {
    return Optional.ofNullable(conflictTasks.get(key(tenantId, taskId)));
  }

  @Override
  public List<ConflictTask> findOpenByResource(long tenantId, long resourceUnitId) {
    return conflictTasks.values().stream()
        .filter(t -> t.tenantId == tenantId && t.resourceUnitId == resourceUnitId
            && t.status == com.company.alop.operations.api.enums.ConflictTaskStatus.OPEN)
        .toList();
  }

  @Override
  public void save(ConflictTask conflictTask) {
    conflictTasks.put(key(conflictTask.tenantId, conflictTask.id), conflictTask);
  }
}
