package cc.ivera.alop.operations.infrastructure.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.workflow.api.rpc.WorkflowApprovalRpcService;
import java.util.Optional;
import org.apache.dubbo.rpc.RpcException;
import org.junit.jupiter.api.Test;

class DubboWorkflowApprovalAdapterTest {

  @Test
  void startsAndFindsApprovalAndFailsClosedOnRpcFailure() {
    WorkflowApprovalRpcService stub = new WorkflowApprovalRpcService() {
      @Override
      public WorkflowApprovalReply startApproval(WorkflowStartRequest request) {
        if (request.businessId() == 999L) {
          throw new RuntimeException("workflow unavailable");
        }
        if (request.businessId() == 403L) {
          throw new RpcException(RpcException.FORBIDDEN_EXCEPTION, "INTERNAL_TOKEN_REQUIRED");
        }
        return WorkflowApprovalReply.foundSnapshot(11L, "WF-11", request.processKey(), "RUNNING", 22L);
      }

      @Override
      public WorkflowApprovalReply findApproval(long tenantId, String businessType, long businessId) {
        if (businessId == 404L) {
          return WorkflowApprovalReply.notFound();
        }
        if (businessId == 403L) {
          return WorkflowApprovalReply.failure(403, "INTERNAL_TOKEN_REQUIRED", "denied");
        }
        return WorkflowApprovalReply.foundSnapshot(11L, "WF-11", "work_order_quote", "APPROVED", null);
      }
    };

    DubboWorkflowApprovalAdapter adapter = new DubboWorkflowApprovalAdapter(stub);
    WorkflowApprovalPort.ApprovalSnapshot started = adapter.startApproval(
        new WorkflowApprovalPort.StartApprovalRequest(
            100L, 10L, "work_order_quote", 1, "WORK_ORDER_QUOTE", 101L, "MEDIUM", null, null));
    assertEquals("WF-11", started.instanceId());
    assertEquals(22L, started.initialTaskId());

    assertTrue(adapter.findApproval(100L, "WORK_ORDER_QUOTE", 404L).isEmpty());
    Optional<WorkflowApprovalPort.ApprovalSnapshot> approved =
        adapter.findApproval(100L, "WORK_ORDER_QUOTE", 101L);
    assertTrue(approved.isPresent());
    assertTrue(approved.get().isApproved());

    BusinessException err = assertThrows(BusinessException.class, () -> adapter.startApproval(
        new WorkflowApprovalPort.StartApprovalRequest(
            100L, 10L, "work_order_quote", 1, "WORK_ORDER_QUOTE", 999L, "HIGH", null, null)));
    assertEquals(WorkflowApprovalPort.WORKFLOW_UNAVAILABLE.code(), err.error().code());

    BusinessException startAuthErr = assertThrows(BusinessException.class, () -> adapter.startApproval(
        new WorkflowApprovalPort.StartApprovalRequest(
            100L, 10L, "work_order_quote", 1, "WORK_ORDER_QUOTE", 403L, "HIGH", null, null)));
    assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), startAuthErr.error().code());

    BusinessException findAuthErr = assertThrows(BusinessException.class,
        () -> adapter.findApproval(100L, "WORK_ORDER_QUOTE", 403L));
    assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), findAuthErr.error().code());
  }
}
