package cc.ivera.alop.operations.infrastructure.client;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.operations.api.client.OperationsClient;
import cc.ivera.alop.operations.api.dto.WorkOrderDto;
import cc.ivera.alop.operations.api.enums.WorkOrderPriority;
import cc.ivera.alop.operations.api.enums.WorkOrderStatus;
import cc.ivera.alop.operations.api.enums.WorkOrderType;
import cc.ivera.alop.operations.api.rpc.OperationsInternalRpcService;
import cc.ivera.alop.operations.api.rpc.OperationsInternalRpcService.WorkOrderListReply;
import cc.ivera.alop.operations.api.rpc.OperationsInternalRpcService.WorkOrderRecord;
import cc.ivera.alop.operations.api.rpc.OperationsInternalRpcService.WorkOrderReply;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.apache.dubbo.rpc.RpcException;

/**
 * Fail-closed Dubbo 3 Triple client implementing {@link OperationsClient}.
 *
 * <p>Only {@code found=false} maps to empty; rejected internal credentials surface as
 * {@code INTERNAL_AUTH_FAILED} and transport/protocol faults as {@code DEPENDENCY_UNAVAILABLE}.
 */
public class DubboOperationsClient implements OperationsClient {

  private final OperationsInternalRpcService rpcService;

  public DubboOperationsClient(OperationsInternalRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public Optional<WorkOrderDto> findWorkOrder(long tenantId, long workOrderId) {
    try {
      WorkOrderReply reply = RpcTenantContext.withTenant(
          tenantId, () -> rpcService.findWorkOrder(tenantId, workOrderId));
      if (reply == null) {
        throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
      }
      if (!reply.found() || reply.workOrder() == null) {
        return Optional.empty();
      }
      return Optional.of(toDto(reply.workOrder()));
    } catch (RpcException ex) {
      throw translateRpcException(ex);
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
    }
  }

  @Override
  public List<WorkOrderDto> listOpenWorkOrders(long tenantId) {
    try {
      WorkOrderListReply reply = RpcTenantContext.withTenant(
          tenantId, () -> rpcService.listOpenWorkOrders(tenantId));
      if (reply == null) {
        throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
      }
      List<WorkOrderDto> out = new ArrayList<>();
      if (reply.items() != null) {
        for (WorkOrderRecord r : reply.items()) {
          if (r != null) {
            out.add(toDto(r));
          }
        }
      }
      return out;
    } catch (RpcException ex) {
      throw translateRpcException(ex);
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
    }
  }

  private static WorkOrderDto toDto(WorkOrderRecord r) {
    return new WorkOrderDto(
        r.id(),
        r.tenantId(),
        r.workOrderNo(),
        WorkOrderType.valueOf(r.workOrderType() == null ? "OTHER" : r.workOrderType()),
        r.resourceUnitId(),
        r.customerId(),
        r.agreementId(),
        r.externalTicketId(),
        WorkOrderPriority.valueOf(r.priority() == null ? "MEDIUM" : r.priority()),
        WorkOrderStatus.valueOf(r.status() == null ? "OPEN" : r.status()),
        r.assigneeId(),
        r.slaDueAtIso() == null ? null : Instant.parse(r.slaDueAtIso()),
        r.description(),
        r.version(),
        r.createdAtIso() == null ? null : Instant.parse(r.createdAtIso()),
        r.updatedAtIso() == null ? null : Instant.parse(r.updatedAtIso()));
  }

  private static BusinessException translateRpcException(RpcException ex) {
    if (ex.isForbidden()
        || (ex.getMessage() != null
            && (ex.getMessage().contains("INTERNAL_TOKEN_REQUIRED")
                || ex.getMessage().contains("INTERNAL_TENANT_REQUIRED")))) {
      return new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
    }
    return new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
  }
}
