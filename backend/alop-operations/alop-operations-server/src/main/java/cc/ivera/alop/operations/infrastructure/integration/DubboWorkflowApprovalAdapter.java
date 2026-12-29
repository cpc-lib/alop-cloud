package cc.ivera.alop.operations.infrastructure.integration;

import cc.ivera.alop.workflow.api.rpc.WorkflowApprovalRpcService;

/**
 * Operations-scoped alias of the shared fail-closed Dubbo 3 Triple
 * {@link cc.ivera.alop.framework.rpc.workflow.DubboWorkflowApprovalAdapter}.
 */
public class DubboWorkflowApprovalAdapter
    extends cc.ivera.alop.framework.rpc.workflow.DubboWorkflowApprovalAdapter {

  public DubboWorkflowApprovalAdapter(WorkflowApprovalRpcService rpcService) {
    super(rpcService);
  }
}
