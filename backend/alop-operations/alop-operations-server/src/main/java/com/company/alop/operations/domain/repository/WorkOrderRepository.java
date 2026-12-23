package com.company.alop.operations.domain.repository;

import com.company.alop.operations.domain.workorder.OperationWorkOrder;
import com.company.alop.operations.domain.workorder.WorkOrderLog;
import java.util.List;
import java.util.Optional;

public interface WorkOrderRepository {

  Optional<OperationWorkOrder> findWorkOrder(long tenantId, long workOrderId);

  Optional<OperationWorkOrder> findByExternalTicketId(long tenantId, String externalTicketId);

  List<OperationWorkOrder> findOpenWorkOrders(long tenantId);

  List<OperationWorkOrder> findByCustomer(long tenantId, long customerId);

  void save(OperationWorkOrder workOrder);

  void appendLog(WorkOrderLog log);

  List<WorkOrderLog> findLogs(long tenantId, long workOrderId);
}
