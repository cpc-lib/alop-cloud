package cc.ivera.alop.workflow.api.rpc;

import java.io.Serializable;

/**
 * Dubbo 3 Triple internal RPC contract for starting and querying approval instances in
 * {@code alop-workflow}. Carries only compact routing variables (never full business aggregates
 * or PII).
 */
public interface WorkflowApprovalRpcService {

  WorkflowApprovalReply startApproval(WorkflowStartRequest request);

  WorkflowApprovalReply findApproval(long tenantId, String businessType, long businessId);

  record WorkflowStartRequest(
      long tenantId,
      long starterId,
      String processKey,
      int processVersion,
      String businessType,
      long businessId,
      String amountLevel,
      String discountLevel,
      String creditLevel) implements Serializable {}

  record WorkflowApprovalReply(
      boolean ok,
      boolean found,
      long instanceRecordId,
      String instanceId,
      String processKey,
      String status,
      Long initialTaskId,
      int httpStatus,
      String errorCode,
      String errorMessage) implements Serializable {

    public static WorkflowApprovalReply foundSnapshot(
        long instanceRecordId, String instanceId, String processKey, String status, Long initialTaskId) {
      return new WorkflowApprovalReply(
          true, true, instanceRecordId, instanceId, processKey, status, initialTaskId, 200, null, null);
    }

    public static WorkflowApprovalReply notFound() {
      return new WorkflowApprovalReply(true, false, 0L, null, null, null, null, 404, null, null);
    }

    public static WorkflowApprovalReply failure(int httpStatus, String code, String message) {
      return new WorkflowApprovalReply(false, false, 0L, null, null, null, null, httpStatus, code, message);
    }
  }
}
