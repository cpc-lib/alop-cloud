package cc.ivera.alop.workflow.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.workflow.application.service.WorkflowApprovalService;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "WORKFLOW")
@RequestMapping("/api/admin/v1/workflow")
public class WorkflowV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final WorkflowApprovalService service;

  public WorkflowV1Controller(WorkflowApprovalService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record StartProcessReq(
      String processKey, int processVersion, String businessType, long businessId,
      String amountLevel, String discountLevel, String creditLevel) {}

  public record CompleteTaskReq(String decision, String comment, int version) {}

  @RequirePermission("asset:edit")
  @PostMapping("/instances")
  public ResponseEntity<ApiEnvelope<WorkflowApprovalService.StartResult>> startProcess(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody StartProcessReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.startProcess(
        actor.tenantId(), actor.userId(), req.processKey(), req.processVersion(),
        req.businessType(), req.businessId(), req.amountLevel(), req.discountLevel(), req.creditLevel()));
  }

  @RequirePermission("asset:approve")
  @PostMapping("/tasks/{taskId}/complete")
  public ResponseEntity<ApiEnvelope<WorkflowApprovalService.WorkflowInstanceRecord>> completeTask(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("taskId") long taskId,
      @RequestBody CompleteTaskReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.completeTask(
        actor.tenantId(), actor.userId(), taskId, req.decision(), req.comment(), req.version()));
  }

  @RequirePermission("asset:view")
  @GetMapping("/tasks/pending")
  public ResponseEntity<ApiEnvelope<List<WorkflowApprovalService.WorkflowTaskRecord>>> listPendingTasks(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listPendingTasks(actor.tenantId()));
  }

  @RequirePermission("asset:view")
  @GetMapping("/instances")
  public ResponseEntity<ApiEnvelope<WorkflowApprovalService.WorkflowInstanceRecord>> getInstance(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam("businessType") String businessType,
      @RequestParam("businessId") long businessId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.findInstanceByBusiness(actor.tenantId(), businessType, businessId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED)));
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, SqlAction<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("WORKFLOW_UNAVAILABLE", "Workflow dependency unavailable", tid));
    }
  }
}
