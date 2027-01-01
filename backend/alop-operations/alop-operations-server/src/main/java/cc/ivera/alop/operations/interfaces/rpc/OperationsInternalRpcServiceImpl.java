package cc.ivera.alop.operations.interfaces.rpc;

import cc.ivera.alop.operations.api.client.OperationsClient;
import cc.ivera.alop.operations.api.dto.WorkOrderDto;
import cc.ivera.alop.operations.api.rpc.OperationsInternalRpcService;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService(version = "1.0.0", group = "alop")
public class OperationsInternalRpcServiceImpl implements OperationsInternalRpcService {

  private final OperationsClient operationsClient;

  public OperationsInternalRpcServiceImpl(OperationsClient operationsClient) {
    this.operationsClient = Objects.requireNonNull(
        operationsClient, "operationsClient must not be null");
  }

  @Override
  public WorkOrderReply findWorkOrder(long tenantId, long workOrderId) {
    Optional<WorkOrderDto> found = operationsClient.findWorkOrder(tenantId, workOrderId);
    return found.map(dto -> WorkOrderReply.present(toRecord(dto)))
        .orElseGet(WorkOrderReply::empty);
  }

  @Override
  public WorkOrderListReply listOpenWorkOrders(long tenantId) {
    List<WorkOrderDto> list = operationsClient.listOpenWorkOrders(tenantId);
    List<WorkOrderRecord> out = new ArrayList<>();
    if (list != null) {
      for (WorkOrderDto dto : list) {
        if (dto != null) {
          out.add(toRecord(dto));
        }
      }
    }
    return new WorkOrderListReply(out);
  }

  private static WorkOrderRecord toRecord(WorkOrderDto dto) {
    return new WorkOrderRecord(
        dto.id(),
        dto.tenantId(),
        dto.workOrderNo(),
        dto.workOrderType() == null ? "OTHER" : dto.workOrderType().name(),
        dto.resourceUnitId(),
        dto.customerId(),
        dto.agreementId(),
        dto.externalTicketId(),
        dto.priority() == null ? "MEDIUM" : dto.priority().name(),
        dto.status() == null ? "OPEN" : dto.status().name(),
        dto.assigneeId(),
        dto.slaDueAt() == null ? null : dto.slaDueAt().toString(),
        dto.description(),
        dto.version(),
        dto.createdAt() == null ? null : dto.createdAt().toString(),
        dto.updatedAt() == null ? null : dto.updatedAt().toString());
  }
}
