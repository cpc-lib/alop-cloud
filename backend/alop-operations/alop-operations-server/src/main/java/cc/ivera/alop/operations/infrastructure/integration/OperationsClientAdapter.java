package cc.ivera.alop.operations.infrastructure.integration;

import cc.ivera.alop.operations.api.client.OperationsClient;
import cc.ivera.alop.operations.api.dto.WorkOrderDto;
import cc.ivera.alop.operations.application.query.OperationsQueries;
import cc.ivera.alop.operations.application.query.OperationsQueryHandler;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** In-process adapter exposing operations read queries through the published API contract. */
public class OperationsClientAdapter implements OperationsClient {

  private final OperationsQueryHandler queryHandler;

  public OperationsClientAdapter(OperationsQueryHandler queryHandler) {
    this.queryHandler = Objects.requireNonNull(queryHandler, "queryHandler must not be null");
  }

  @Override
  public Optional<WorkOrderDto> findWorkOrder(long tenantId, long workOrderId) {
    return queryHandler.getWorkOrder(new OperationsQueries.GetWorkOrderQuery(tenantId, workOrderId));
  }

  @Override
  public List<WorkOrderDto> listOpenWorkOrders(long tenantId) {
    return queryHandler.listOpenWorkOrders(new OperationsQueries.ListOpenWorkOrdersQuery(tenantId));
  }
}
