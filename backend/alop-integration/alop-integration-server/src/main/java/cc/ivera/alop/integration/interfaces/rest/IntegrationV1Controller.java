package cc.ivera.alop.integration.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.integration.application.service.IntegrationTaskService;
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
@DataScope(resourceType = "INTEGRATION")
@RequestMapping("/api/admin/v1/integration")
public class IntegrationV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final IntegrationTaskService service;

  public IntegrationV1Controller(IntegrationTaskService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreateTaskReq(
      String taskType, String businessType, Long businessId, String eventId,
      String lastErrorCode, String lastErrorMessage) {}
  public record TaskActionReq(String reason) {}
  public record ManualReq(String errorCode, String errorMessage) {}
  public record ExportReq(String taskNo, String exportType, String requestJson) {}
  public record CompleteExportReq(Long fileId) {}
  public record ImportReq(String taskNo, String importType, long sourceFileId) {}
  public record CompleteImportReq(long totalRows, long successRows, long failedRows) {}

  @RequirePermission("platform:integration:retry")
  @GetMapping("/tasks")
  public ResponseEntity<ApiEnvelope<List<IntegrationTaskService.IntegrationTaskRecord>>> listTasks(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listTasks(actor.tenantId(), status));
  }

  @RequirePermission("platform:integration:retry")
  @PostMapping("/tasks")
  public ResponseEntity<ApiEnvelope<IntegrationTaskService.IntegrationTaskRecord>> createTask(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateTaskReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return execute(tid, () -> service.createTask(
        actor.tenantId(), actor.userId(), req.taskType(), req.businessType(), req.businessId(),
        req.eventId(), req.lastErrorCode(), req.lastErrorMessage(), tid));
  }

  @RequirePermission("platform:integration:retry")
  @PostMapping("/tasks/{taskId}/retry")
  public ResponseEntity<ApiEnvelope<IntegrationTaskService.IntegrationTaskRecord>> retryTask(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("taskId") long taskId,
      @RequestBody(required = false) TaskActionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return execute(tid, () -> service.retryTask(
        actor.tenantId(), actor.userId(), taskId, req != null ? req.reason() : "manual_retry", tid));
  }

  @RequirePermission("platform:integration:retry")
  @PostMapping("/tasks/{taskId}/manual-required")
  public ResponseEntity<ApiEnvelope<IntegrationTaskService.IntegrationTaskRecord>> manualRequired(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("taskId") long taskId,
      @RequestBody ManualReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return execute(tid, () -> service.markManualRequired(
        actor.tenantId(), actor.userId(), taskId, req.errorCode(), req.errorMessage(), tid));
  }

  @RequirePermission("platform:integration:retry")
  @PostMapping("/tasks/{taskId}/resolve")
  public ResponseEntity<ApiEnvelope<IntegrationTaskService.IntegrationTaskRecord>> resolveTask(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("taskId") long taskId,
      @RequestBody(required = false) TaskActionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return execute(tid, () -> service.resolveTask(
        actor.tenantId(), actor.userId(), taskId, req != null ? req.reason() : "resolved", tid));
  }

  @RequirePermission("platform:integration:retry")
  @PostMapping("/tasks/{taskId}/cancel")
  public ResponseEntity<ApiEnvelope<IntegrationTaskService.IntegrationTaskRecord>> cancelTask(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("taskId") long taskId,
      @RequestBody(required = false) TaskActionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return execute(tid, () -> service.cancelTask(
        actor.tenantId(), actor.userId(), taskId, req != null ? req.reason() : "cancelled", tid));
  }

  @RequirePermission("platform:integration:retry")
  @GetMapping("/exports")
  public ResponseEntity<ApiEnvelope<List<IntegrationTaskService.ExportTaskRecord>>> listExports(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listExports(actor.tenantId(), status, limit));
  }

  @RequirePermission("platform:integration:retry")
  @PostMapping("/exports")
  public ResponseEntity<ApiEnvelope<IntegrationTaskService.ExportTaskRecord>> createExport(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody ExportReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return execute(tid, () -> service.createExport(
        actor.tenantId(), actor.userId(), req.taskNo(), req.exportType(), req.requestJson(), tid));
  }

  @RequirePermission("platform:integration:retry")
  @PostMapping("/exports/{exportId}/complete")
  public ResponseEntity<ApiEnvelope<IntegrationTaskService.ExportTaskRecord>> completeExport(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("exportId") long exportId,
      @RequestBody CompleteExportReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return execute(tid, () -> service.completeExport(
        actor.tenantId(), actor.userId(), exportId, req.fileId(), tid));
  }

  @RequirePermission("platform:integration:retry")
  @GetMapping("/imports")
  public ResponseEntity<ApiEnvelope<List<IntegrationTaskService.ImportTaskRecord>>> listImports(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listImports(actor.tenantId(), status, limit));
  }

  @RequirePermission("platform:integration:retry")
  @PostMapping("/imports")
  public ResponseEntity<ApiEnvelope<IntegrationTaskService.ImportTaskRecord>> createImport(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody ImportReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return execute(tid, () -> service.createImport(
        actor.tenantId(), actor.userId(), req.taskNo(), req.importType(), req.sourceFileId(), tid));
  }

  @RequirePermission("platform:integration:retry")
  @PostMapping("/imports/{importId}/complete")
  public ResponseEntity<ApiEnvelope<IntegrationTaskService.ImportTaskRecord>> completeImport(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("importId") long importId,
      @RequestBody CompleteImportReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return execute(tid, () -> service.completeImport(
        actor.tenantId(), actor.userId(), importId, req.totalRows(), req.successRows(), req.failedRows(), tid));
  }

  @RequirePermission("audit:view")
  @GetMapping("/audits")
  public ResponseEntity<ApiEnvelope<List<IntegrationTaskService.AuditLogRecord>>> listAudits(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam("businessType") String businessType,
      @RequestParam("businessId") long businessId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listAuditTrail(actor.tenantId(), businessType, businessId));
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, SqlAction<T> action) {
    String tid = normalizeTraceId(traceId);
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INTEGRATION_UNAVAILABLE", "Integration dependency unavailable", tid));
    }
  }
}
