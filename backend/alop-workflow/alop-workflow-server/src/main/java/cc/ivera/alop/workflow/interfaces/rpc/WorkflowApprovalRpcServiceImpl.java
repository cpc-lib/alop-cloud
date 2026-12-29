package cc.ivera.alop.workflow.interfaces.rpc;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.workflow.api.rpc.WorkflowApprovalRpcService;
import cc.ivera.alop.workflow.application.service.WorkflowApprovalService;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import org.apache.dubbo.config.annotation.DubboService;

/**
 * Dubbo 3 Triple provider exposing {@link WorkflowApprovalRpcService} over {@code alop-workflow}.
 */
@DubboService(version = "1.0.0", group = "alop")
public class WorkflowApprovalRpcServiceImpl implements WorkflowApprovalRpcService {

  private final WorkflowApprovalService service;

  public WorkflowApprovalRpcServiceImpl(WorkflowApprovalService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  @Override
  public WorkflowApprovalReply startApproval(WorkflowStartRequest req) {
    if (req == null || req.tenantId() <= 0) {
      return WorkflowApprovalReply.failure(400, "INVALID_REQUEST", "tenantId is required");
    }
    try {
      int version = req.processVersion() > 0 ? req.processVersion() : 1;
      WorkflowApprovalService.StartResult result = service.startProcess(
          req.tenantId(), req.starterId(), req.processKey(), version,
          req.businessType(), req.businessId(),
          req.amountLevel(), req.discountLevel(), req.creditLevel());
      WorkflowApprovalService.WorkflowInstanceRecord inst = result.instance();
      Long taskId = result.initialTask() == null ? null : result.initialTask().id();
      return WorkflowApprovalReply.foundSnapshot(
          inst.id(), inst.instanceId(), inst.processKey(), inst.status(), taskId);
    } catch (BusinessException ex) {
      return WorkflowApprovalReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return WorkflowApprovalReply.failure(503, "WORKFLOW_UNAVAILABLE", "Workflow dependency unavailable");
    }
  }

  @Override
  public WorkflowApprovalReply findApproval(long tenantId, String businessType, long businessId) {
    if (tenantId <= 0 || businessType == null || businessType.isBlank() || businessId <= 0) {
      return WorkflowApprovalReply.failure(400, "INVALID_REQUEST", "tenantId, businessType and businessId are required");
    }
    try {
      Optional<WorkflowApprovalService.WorkflowInstanceRecord> found =
          service.findInstanceByBusiness(tenantId, businessType, businessId);
      if (found.isEmpty()) {
        return WorkflowApprovalReply.notFound();
      }
      WorkflowApprovalService.WorkflowInstanceRecord inst = found.get();
      return WorkflowApprovalReply.foundSnapshot(
          inst.id(), inst.instanceId(), inst.processKey(), inst.status(), null);
    } catch (BusinessException ex) {
      return WorkflowApprovalReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return WorkflowApprovalReply.failure(503, "WORKFLOW_UNAVAILABLE", "Workflow dependency unavailable");
    }
  }
}
