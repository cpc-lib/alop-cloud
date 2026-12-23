package com.company.alop.operations.application.query;

import com.company.alop.operations.api.dto.ComplaintDto;
import com.company.alop.operations.api.dto.ConflictTaskDto;
import com.company.alop.operations.api.dto.HandoverOperationDto;
import com.company.alop.operations.api.dto.MaintenanceOrderDto;
import com.company.alop.operations.api.dto.RenovationOrderDto;
import com.company.alop.operations.api.dto.WorkOrderDto;
import java.util.List;

/** Read-side query contracts for operations. */
public final class OperationsQueries {

  private OperationsQueries() {}

  public record ListOpenWorkOrdersQuery(long tenantId) {}

  public record GetWorkOrderQuery(long tenantId, long workOrderId) {}

  public record ListCustomerWorkOrdersQuery(long tenantId, long customerId) {}

  public record ListCustomerComplaintsQuery(long tenantId, long customerId) {}

  public record GetRenovationQuery(long tenantId, long renovationOrderId) {}

  public record GetMaintenanceQuery(long tenantId, long maintenanceOrderId) {}

  public record GetHandoverQuery(long tenantId, long handoverId) {}

  public record ListOpenConflictTasksQuery(long tenantId, long resourceUnitId) {}

  public record OperationsDashboardView(
      long tenantId,
      int openWorkOrders,
      int slaBreachedWorkOrders,
      List<WorkOrderDto> workOrders,
      List<RenovationOrderDto> renovations,
      List<MaintenanceOrderDto> maintenances,
      List<ComplaintDto> complaints,
      List<HandoverOperationDto> handovers,
      List<ConflictTaskDto> openConflictTasks) {}
}
