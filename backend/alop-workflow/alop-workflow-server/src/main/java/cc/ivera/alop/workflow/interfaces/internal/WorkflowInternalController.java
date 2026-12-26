package cc.ivera.alop.workflow.interfaces.internal;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.security.InternalTokenVerifier;
import cc.ivera.alop.workflow.application.service.WorkflowApprovalService;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal token-verified workflow facade for domain services (agreement, operations, payment,
 * finance, HR extensions). Enforces strict business-data vs approval-data separation by accepting
 * only compact routing variables ({@code tenantId}, {@code businessId}, {@code amountLevel},
 * {@code discountLevel}, {@code creditLevel}) — never full business aggregates.
 */
@RestController
@RequestMapping("/internal/workflow/v1")
public class WorkflowInternalController {

  private final WorkflowApprovalService service;
  private final InternalTokenVerifier tokenVerifier;

  public WorkflowInternalController(
      WorkflowApprovalService service,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.tokenVerifier = new InternalTokenVerifier(internalAuthToken);
  }

  public record InternalStartProcessReq(
      long tenantId,
      long starterId,
      String processKey,
      int processVersion,
      String businessType,
      long businessId,
      String amountLevel,
      String discountLevel,
      String creditLevel) {}

  public record InternalCompleteTaskReq(
      long tenantId,
      long approverId,
      String decision,
      String comment,
      int version) {}

  @PostMapping("/instances")
  public ResponseEntity<ApiEnvelope<WorkflowApprovalService.StartResult>> startProcess(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestBody InternalStartProcessReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    ResponseEntity<ApiEnvelope<WorkflowApprovalService.StartResult>> denied = verifyToken(token, tid);
    if (denied != null) {
      return denied;
    }
    try {
      WorkflowApprovalService.StartResult result = service.startProcess(
          req.tenantId(), req.starterId(), req.processKey(), req.processVersion(),
          req.businessType(), req.businessId(), req.amountLevel(), req.discountLevel(), req.creditLevel());
      return ResponseEntity.ok(ApiEnvelope.ok(result, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("WORKFLOW_UNAVAILABLE", "Workflow dependency unavailable", tid));
    }
  }

  @GetMapping("/instances")
  public ResponseEntity<ApiEnvelope<WorkflowApprovalService.WorkflowInstanceRecord>> getInstanceByBusiness(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestParam("tenantId") long tenantId,
      @RequestParam("businessType") String businessType,
      @RequestParam("businessId") long businessId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    ResponseEntity<ApiEnvelope<WorkflowApprovalService.WorkflowInstanceRecord>> denied = verifyToken(token, tid);
    if (denied != null) {
      return denied;
    }
    try {
      WorkflowApprovalService.WorkflowInstanceRecord rec =
          service.findInstanceByBusiness(tenantId, businessType, businessId)
              .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
      return ResponseEntity.ok(ApiEnvelope.ok(rec, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("WORKFLOW_UNAVAILABLE", "Workflow dependency unavailable", tid));
    }
  }

  @PostMapping("/tasks/{taskId}/complete")
  public ResponseEntity<ApiEnvelope<WorkflowApprovalService.WorkflowInstanceRecord>> completeTask(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @PathVariable("taskId") long taskId,
      @RequestBody InternalCompleteTaskReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    ResponseEntity<ApiEnvelope<WorkflowApprovalService.WorkflowInstanceRecord>> denied = verifyToken(token, tid);
    if (denied != null) {
      return denied;
    }
    try {
      WorkflowApprovalService.WorkflowInstanceRecord rec = service.completeTask(
          req.tenantId(), req.approverId(), taskId, req.decision(), req.comment(), req.version());
      return ResponseEntity.ok(ApiEnvelope.ok(rec, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("WORKFLOW_UNAVAILABLE", "Workflow dependency unavailable", tid));
    }
  }

  private <T> ResponseEntity<ApiEnvelope<T>> verifyToken(String token, String tid) {
    InternalTokenVerifier.Result auth = tokenVerifier.verify(token);
    if (auth == InternalTokenVerifier.Result.NOT_CONFIGURED) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INTERNAL_AUTH_NOT_CONFIGURED", "Internal auth token is not configured", tid));
    }
    if (auth == InternalTokenVerifier.Result.DENIED) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(ApiEnvelope.error("INTERNAL_ACCESS_DENIED", "Invalid internal auth token", tid));
    }
    return null;
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
