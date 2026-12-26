package cc.ivera.alop.operations.domain.service;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.operations.api.enums.WorkOrderPriority;
import cc.ivera.alop.operations.api.enums.WorkOrderType;
import cc.ivera.alop.operations.domain.event.WorkOrderSlaViolatedEvent;
import cc.ivera.alop.operations.domain.handoveroperation.HandoverOperation;
import cc.ivera.alop.operations.domain.maintenance.MaintenanceOrder;
import cc.ivera.alop.operations.domain.model.OperationsErrors;
import cc.ivera.alop.operations.domain.policy.MaintenanceLeasePolicy;
import cc.ivera.alop.operations.domain.policy.RenovationConflictPolicy;
import cc.ivera.alop.operations.domain.policy.WorkOrderSlaPolicy;
import cc.ivera.alop.operations.domain.renovation.RenovationOrder;
import cc.ivera.alop.operations.domain.model.TimeWindow;
import cc.ivera.alop.operations.domain.sla.SlaEvaluator;
import cc.ivera.alop.operations.domain.workorder.OperationWorkOrder;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Pure domain service coordinating operations aggregates without framework dependencies. */
public class OperationsDomainService {

  public OperationWorkOrder createWorkOrder(
      long id, long tenantId, String workOrderNo, WorkOrderType type, Long resourceUnitId,
      Long customerId, Long agreementId, String externalTicketId, WorkOrderPriority priority,
      Instant slaDueAt, String description, Instant now) {
    Instant effectiveDueAt = slaDueAt == null
        ? WorkOrderSlaPolicy.dueAt(priority, now) : slaDueAt;
    WorkOrderSlaPolicy.validateDeadline(now, effectiveDueAt);
    return OperationWorkOrder.create(id, tenantId, workOrderNo, type, resourceUnitId, customerId,
        agreementId, externalTicketId, priority, effectiveDueAt, description, now);
  }

  public RenovationOrder createRenovation(
      long id, long tenantId, String renovationNo, long resourceUnitId,
      Instant startTime, Instant endTime, String reason) {
    return RenovationOrder.create(id, tenantId, renovationNo, resourceUnitId, startTime, endTime, reason);
  }

  public List<TimeWindow> detectRenovationConflicts(
      RenovationOrder renovation, List<TimeWindow> futureLeaseWindows) {
    return RenovationConflictPolicy.findConflicts(renovation, futureLeaseWindows);
  }

  public MaintenanceOrder createMaintenance(
      long id, long tenantId, String maintenanceNo, long resourceUnitId, boolean emergency,
      Instant plannedStart, Instant plannedEnd, String problem,
      boolean activeLeaseExists, boolean leaseImpactApproved) {
    MaintenanceLeasePolicy.assertLeaseSafe(activeLeaseExists, leaseImpactApproved);
    return MaintenanceOrder.create(id, tenantId, maintenanceNo, resourceUnitId, emergency,
        plannedStart, plannedEnd, problem, activeLeaseExists, leaseImpactApproved);
  }

  public Optional<WorkOrderSlaViolatedEvent> evaluateSla(OperationWorkOrder workOrder, Instant now) {
    return SlaEvaluator.evaluate(workOrder, now);
  }

  public HandoverOperation createHandover(
      long id, long tenantId, String handoverNo, long agreementId, long resourceUnitId,
      cc.ivera.alop.operations.api.enums.HandoverType type, boolean fixedUtilityMode) {
    return HandoverOperation.create(id, tenantId, handoverNo, agreementId, resourceUnitId,
        type, fixedUtilityMode);
  }

  public void requireSameTenant(long expectedTenantId, long actualTenantId) {
    if (expectedTenantId <= 0 || expectedTenantId != actualTenantId) {
      throw new BusinessException(OperationsErrors.NOT_FOUND);
    }
  }
}
