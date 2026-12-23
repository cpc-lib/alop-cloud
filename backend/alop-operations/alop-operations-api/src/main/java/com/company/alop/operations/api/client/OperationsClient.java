package com.company.alop.operations.api.client;

import com.company.alop.operations.api.dto.WorkOrderDto;
import java.util.List;
import java.util.Optional;

/** Published read contracts for consumers that need authoritative operations data. */
public interface OperationsClient {

  Optional<WorkOrderDto> findWorkOrder(long tenantId, long workOrderId);

  List<WorkOrderDto> listOpenWorkOrders(long tenantId);
}
