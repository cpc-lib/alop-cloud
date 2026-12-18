package com.company.alop.integration.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.integration.application.service.IntegrationTaskService;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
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

  public record TaskActionReq(String reason) {}
  public record ManualReq(String errorCode, String errorMessage) {}
  public record ExportReq(String taskNo, String exportType, String requestJson) {}
  public record ImportReq(String taskNo, String importType, long sourceFileId) {}

  @RequirePermission("platform:integration:retry")
  @GetMapping("/tasks")
  public ResponseEntity<Map<String, Object>> listTasks(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listTasks(actor.tenantId(), status));
  }

  @RequirePermission("platform:integration:retry")
  @PostMapping("/tasks/{taskId}/retry")
  public ResponseEntity<Map<String, Object>> retryTask(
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
  public ResponseEntity<Map<String, Object>> manualRequired(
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
  public ResponseEntity<Map<String, Object>> resolveTask(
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
  public ResponseEntity<Map<String, Object>> cancelTask(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("taskId") long taskId,
      @RequestBody(required = false) TaskActionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return execute(tid, () -> service.cancelTask(
        actor.tenantId(), actor.userId(), taskId, req != null ? req.reason() : "cancelled", tid));
  }

  @RequirePermission("platform:integration:retry")
  @PostMapping("/exports")
  public ResponseEntity<Map<String, Object>> createExport(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody ExportReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return execute(tid, () -> service.createExport(
        actor.tenantId(), actor.userId(), req.taskNo(), req.exportType(), req.requestJson(), tid));
  }

  @RequirePermission("platform:integration:retry")
  @PostMapping("/imports")
  public ResponseEntity<Map<String, Object>> createImport(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody ImportReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return execute(tid, () -> service.createImport(
        actor.tenantId(), actor.userId(), req.taskNo(), req.importType(), req.sourceFileId(), tid));
  }

  @RequirePermission("audit:view")
  @GetMapping("/audits")
  public ResponseEntity<Map<String, Object>> listAudits(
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

  private static ResponseEntity<Map<String, Object>> execute(String traceId, SqlAction<?> action) {
    String tid = normalizeTraceId(traceId);
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid);
      if (data != null) body.put("data", data);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "INTEGRATION_UNAVAILABLE", "message", "Integration dependency unavailable", "traceId", tid));
    }
  }
}
