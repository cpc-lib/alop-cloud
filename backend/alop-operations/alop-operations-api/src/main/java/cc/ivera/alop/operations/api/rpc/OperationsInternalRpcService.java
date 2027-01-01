package cc.ivera.alop.operations.api.rpc;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Dubbo 3 Triple internal RPC contract exposed by {@code alop-operations} (:20817) for
 * tenant-scoped work order read queries.
 */
public interface OperationsInternalRpcService {

  WorkOrderReply findWorkOrder(long tenantId, long workOrderId);

  WorkOrderListReply listOpenWorkOrders(long tenantId);

  record WorkOrderRecord(
      long id,
      long tenantId,
      String workOrderNo,
      String workOrderType,
      Long resourceUnitId,
      Long customerId,
      Long agreementId,
      String externalTicketId,
      String priority,
      String status,
      Long assigneeId,
      String slaDueAtIso,
      String description,
      int version,
      String createdAtIso,
      String updatedAtIso) implements Serializable {}

  record WorkOrderReply(
      boolean found,
      WorkOrderRecord workOrder) implements Serializable {

    public static WorkOrderReply present(WorkOrderRecord workOrder) {
      return new WorkOrderReply(true, workOrder);
    }

    public static WorkOrderReply empty() {
      return new WorkOrderReply(false, null);
    }
  }

  record WorkOrderListReply(
      List<WorkOrderRecord> items) implements Serializable {

    public WorkOrderListReply {
      items = items == null ? new ArrayList<>() : new ArrayList<>(items);
    }
  }
}
