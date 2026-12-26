package cc.ivera.alop.framework.common.workflow;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import java.util.Optional;

/**
 * Zero-dependency anticorruption port decoupling domain services from {@code alop-workflow}.
 * Carries only compact routing variables ({@code tenantId}, {@code businessId}, {@code amountLevel},
 * {@code discountLevel}, {@code creditLevel}) — never full business aggregates or PII.
 */
public interface WorkflowApprovalPort {

  ErrorDefinition WORKFLOW_NOT_CONFIGURED = new ErrorDefinition(
      "WORKFLOW_NOT_CONFIGURED", 503, true, "Workflow approval service is not configured");
  ErrorDefinition WORKFLOW_UNAVAILABLE = new ErrorDefinition(
      "WORKFLOW_UNAVAILABLE", 503, true, "Workflow approval service is temporarily unavailable");

  record StartApprovalRequest(
      long tenantId,
      long starterId,
      String processKey,
      int processVersion,
      String businessType,
      long businessId,
      String amountLevel,
      String discountLevel,
      String creditLevel) {}

  record ApprovalSnapshot(
      long instanceRecordId,
      String instanceId,
      String processKey,
      String status,
      Long initialTaskId) {

    public boolean isApproved() {
      return "APPROVED".equalsIgnoreCase(status);
    }
  }

  /** Whether workflow enforcement is active. Returns {@code false} only for {@link #disabled()}. */
  default boolean isEnabled() {
    return true;
  }

  ApprovalSnapshot startApproval(StartApprovalRequest request);

  Optional<ApprovalSnapshot> findApproval(long tenantId, String businessType, long businessId);

  static WorkflowApprovalPort disabled() {
    return new WorkflowApprovalPort() {
      @Override
      public boolean isEnabled() {
        return false;
      }

      @Override
      public ApprovalSnapshot startApproval(StartApprovalRequest request) {
        return new ApprovalSnapshot(0L, "disabled", request.processKey(), "APPROVED", null);
      }

      @Override
      public Optional<ApprovalSnapshot> findApproval(long tenantId, String businessType, long businessId) {
        return Optional.of(new ApprovalSnapshot(0L, "disabled", "", "APPROVED", null));
      }
    };
  }

  static WorkflowApprovalPort unconfigured() {
    return new WorkflowApprovalPort() {
      @Override
      public ApprovalSnapshot startApproval(StartApprovalRequest request) {
        throw new BusinessException(WORKFLOW_NOT_CONFIGURED);
      }

      @Override
      public Optional<ApprovalSnapshot> findApproval(long tenantId, String businessType, long businessId) {
        throw new BusinessException(WORKFLOW_NOT_CONFIGURED);
      }
    };
  }
}
