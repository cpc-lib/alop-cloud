package cc.ivera.alop.framework.rpc.workflow;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.workflow.api.rpc.WorkflowApprovalRpcService;
import java.util.Objects;
import java.util.Optional;
import org.apache.dubbo.rpc.RpcException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shared fail-closed Dubbo 3 Triple adapter calling {@code alop-workflow}
 * {@link WorkflowApprovalRpcService} across all approval-gated services.
 *
 * <p>Propagates {@link RpcTenantContext}, surfaces {@link CommonErrors#INTERNAL_AUTH_FAILED} on
 * internal auth rejection (never disguising 401/403 as not-found or degraded), and fails closed
 * with {@link WorkflowApprovalPort#WORKFLOW_UNAVAILABLE} on transport/Sentinel degradation.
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
      if (reply == null) {
        throw new BusinessException(WORKFLOW_UNAVAILABLE);
      }
      if (reply.httpStatus() == 401 || reply.httpStatus() == 403) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      if (!reply.ok() || !reply.found()) {
        if (reply.httpStatus() >= 400 && reply.httpStatus() < 500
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
    } catch (RpcException ex) {
      if (isAuthForbidden(ex)) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      log.warn("Dubbo workflow startApproval RPC error for tenant={} business={}/{}: {}",
          req.tenantId(), req.businessType(), req.businessId(), ex.getMessage());
      throw new BusinessException(WORKFLOW_UNAVAILABLE);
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
      if (reply.httpStatus() == 401 || reply.httpStatus() == 403) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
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
    } catch (RpcException ex) {
      if (isAuthForbidden(ex)) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      log.warn("Dubbo workflow findApproval RPC error for tenant={} business={}/{}: {}",
          tenantId, businessType, businessId, ex.getMessage());
      throw new BusinessException(WORKFLOW_UNAVAILABLE);
    } catch (RuntimeException ex) {
      log.warn("Dubbo workflow findApproval failed for tenant={} business={}/{}: {}",
          tenantId, businessType, businessId, ex.getMessage());
      throw new BusinessException(WORKFLOW_UNAVAILABLE);
    }
  }

  private static boolean isAuthForbidden(RpcException ex) {
    return ex.getCode() == RpcException.FORBIDDEN_EXCEPTION
        || (ex.getMessage() != null && ex.getMessage().contains("INTERNAL_TOKEN_REQUIRED"));
  }
}
