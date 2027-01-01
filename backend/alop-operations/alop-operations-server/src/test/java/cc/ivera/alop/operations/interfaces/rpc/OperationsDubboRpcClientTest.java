package cc.ivera.alop.operations.interfaces.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.operations.api.client.OperationsClient;
import cc.ivera.alop.operations.api.dto.WorkOrderDto;
import cc.ivera.alop.operations.api.enums.WorkOrderPriority;
import cc.ivera.alop.operations.api.enums.WorkOrderStatus;
import cc.ivera.alop.operations.api.enums.WorkOrderType;
import cc.ivera.alop.operations.api.rpc.OperationsInternalRpcService;
import cc.ivera.alop.operations.infrastructure.client.DubboOperationsClient;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.apache.dubbo.rpc.RpcException;
import org.junit.jupiter.api.Test;

class OperationsDubboRpcClientTest {

  @Test
  void mapsWorkOrdersAndPreservesAuthVsUnavailableFailureSemantics() {
    Instant now = Instant.parse("2026-12-30T09:00:00Z");
    WorkOrderDto sample = new WorkOrderDto(
        701L, 100L, "WO-701", WorkOrderType.REPAIR, 9001L, 501L, 301L, null,
        WorkOrderPriority.HIGH, WorkOrderStatus.OPEN, 42L, now.plusSeconds(3600),
        "空调漏水", 1, now, now);
    OperationsClient stubAdapter = new OperationsClient() {
      @Override
      public Optional<WorkOrderDto> findWorkOrder(long tenantId, long workOrderId) {
        return (tenantId == 100L && workOrderId == 701L) ? Optional.of(sample) : Optional.empty();
      }

      @Override
      public List<WorkOrderDto> listOpenWorkOrders(long tenantId) {
        return tenantId == 100L ? List.of(sample) : List.of();
      }
    };

    OperationsInternalRpcServiceImpl provider = new OperationsInternalRpcServiceImpl(stubAdapter);
    DubboOperationsClient client = new DubboOperationsClient(provider);

    assertEquals("WO-701", client.findWorkOrder(100L, 701L).orElseThrow().workOrderNo());
    assertTrue(client.findWorkOrder(100L, 999L).isEmpty());
    assertEquals(1, client.listOpenWorkOrders(100L).size());

    DubboOperationsClient forbiddenClient = new DubboOperationsClient(new OperationsInternalRpcService() {
      @Override
      public WorkOrderReply findWorkOrder(long tenantId, long workOrderId) {
        throw new RpcException(RpcException.FORBIDDEN_EXCEPTION, "INTERNAL_TOKEN_REQUIRED");
      }

      @Override
      public WorkOrderListReply listOpenWorkOrders(long tenantId) {
        throw new RpcException(RpcException.FORBIDDEN_EXCEPTION, "INTERNAL_TOKEN_REQUIRED");
      }
    });
    BusinessException authEx = assertThrows(
        BusinessException.class, () -> forbiddenClient.findWorkOrder(100L, 701L));
    assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), authEx.error().code());

    DubboOperationsClient timeoutClient = new DubboOperationsClient(new OperationsInternalRpcService() {
      @Override
      public WorkOrderReply findWorkOrder(long tenantId, long workOrderId) {
        throw new RpcException(RpcException.TIMEOUT_EXCEPTION, "timeout");
      }

      @Override
      public WorkOrderListReply listOpenWorkOrders(long tenantId) {
        throw new RpcException(RpcException.NETWORK_EXCEPTION, "down");
      }
    });
    BusinessException depEx = assertThrows(
        BusinessException.class, () -> timeoutClient.listOpenWorkOrders(100L));
    assertEquals(CommonErrors.DEPENDENCY_UNAVAILABLE.code(), depEx.error().code());
  }
}
