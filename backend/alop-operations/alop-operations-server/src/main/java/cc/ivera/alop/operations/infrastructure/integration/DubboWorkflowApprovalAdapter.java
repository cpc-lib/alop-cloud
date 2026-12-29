package cc.ivera.alop.operations.infrastructure.integration;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.workflow.api.rpc.WorkflowApprovalRpcService;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fail-closed Dubbo 3 Triple adapter calling {@code alop-workflow} {@link WorkflowApprovalRpcService}.
 */
public class DubboWorkflowApprovalAdapter implements WorkflowApprovalPort {

  private static final Logger log = LoggerFactory.getLogger(DubboWorkflowApprovalAdapter.class);

  private final WorkflowApprovalRpcService rpcService;

  public DubboWorkflowApprovalAdapter(WorkflowApprovalRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public ApprovalSnapshot startApproval(StartApprovalRequest req) {
    Objects.requireNonNull(req, "request must not be null");
    try {
      WorkflowApprovalRpcService.WorkflowApprovalReply reply = RpcTenantContext.withTenant(
          req.tenantId(),
          () -> rpcService.startApproval(new WorkflowApprovalRpcService.WorkflowStartRequest(
              req.tenantId(), req.starterId(), req.processKey(),
              req.processVersion() > 0 ? req.processVersion() : 1,
              req.businessType(), req.businessId(),
              req.amountLevel(), req.discountLevel(), req.creditLevel())));
      if (reply == null || !reply.ok() || !reply.found()) {
        if (reply != null && reply.httpStatus() >= 400 && reply.httpStatus() < 500
            && reply.errorCode() != null && !reply.errorCode().isBlank()) {
          throw new BusinessException(new ErrorDefinition(
              reply.errorCode(), reply.httpStatus(), false,
              reply.errorMessage() == null ? "Workflow rejected request" : reply.errorMessage()));
        }
        throw new BusinessException(WORKFLOW_UNAVAILABLE);
      }
      return new ApprovalSnapshot(
          reply.instanceRecordId(),
          reply.instanceId(),
          reply.processKey() == null ? "" : reply.processKey(),
          reply.status(),
          reply.initialTaskId());
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      log.warn("Dubbo workflow startApproval failed for tenant={} business={}/{}: {}",
          req.tenantId(), req.businessType(), req.businessId(), ex.getMessage());
      throw new BusinessException(WORKFLOW_UNAVAILABLE);
    }
  }

  @Override
  public Optional<ApprovalSnapshot> findApproval(long tenantId, String businessType, long businessId) {
    try {
      WorkflowApprovalRpcService.WorkflowApprovalReply reply = RpcTenantContext.withTenant(
          tenantId, () -> rpcService.findApproval(tenantId, businessType, businessId));
      if (reply == null) {
        throw new BusinessException(WORKFLOW_UNAVAILABLE);
      }
      if (!reply.ok()) {
        throw new BusinessException(WORKFLOW_UNAVAILABLE);
      }
      if (!reply.found()) {
        return Optional.empty();
      }
      return Optional.of(new ApprovalSnapshot(
          reply.instanceRecordId(),
          reply.instanceId(),
          reply.processKey() == null ? "" : reply.processKey(),
          reply.status(),
          reply.initialTaskId()));
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      log.warn("Dubbo workflow findApproval failed for tenant={} business={}/{}: {}",
          tenantId, businessType, businessId, ex.getMessage());
      throw new BusinessException(WORKFLOW_UNAVAILABLE);
    }
  }
}
