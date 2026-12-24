package com.company.alop.finance.interfaces.rest;

import com.company.alop.finance.application.service.ReconciliationCenterService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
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
@DataScope(resourceType = "FINANCE")
@RequestMapping("/api/admin/v1/reconciliation")
public class ReconciliationV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final ReconciliationCenterService service;

  public ReconciliationV1Controller(ReconciliationCenterService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record ImportStatementReq(
      String channel,
      LocalDate statementDate,
      Long fileId,
      List<ReconciliationCenterService.StatementItemInput> items) {}

  public record ExecuteBatchReq(String channel, LocalDate statementDate) {}

  public record ResolveExceptionReq(String resolutionType, String resolutionReason) {}

  public record FiveLayerCheckReq(LocalDate statementDate) {}

  public record PullStatementReq(
      String channel,
      String merchantMode,
      String merchantId,
      String credentialRef,
      LocalDate statementDate) {}

  public record PayoutReconciliationReq(
      String channel,
      LocalDate statementDate,
      List<ReconciliationCenterService.PayoutSnapshot> localPayouts) {}

  @RequirePermission("reconciliation:handle")
  @GetMapping("/overview")
  public ResponseEntity<Map<String, Object>> overview(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.getOverview(actor.tenantId()));
  }

  @RequirePermission("reconciliation:handle")
  @GetMapping("/batches")
  public ResponseEntity<Map<String, Object>> listBatches(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "channel", required = false) String channel,
      @RequestParam(value = "statementDate", required = false) LocalDate statementDate,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "30") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items",
        service.listBatches(actor.tenantId(), channel, statementDate, status, limit)));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/statements/import")
  public ResponseEntity<Map<String, Object>> importStatement(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody ImportStatementReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.importChannelStatement(
        actor.tenantId(), req.channel(), req.statementDate(), req.fileId(), req.items()));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/batches/execute")
  public ResponseEntity<Map<String, Object>> executeBatch(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody ExecuteBatchReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.executeReconciliationBatch(
        actor.tenantId(), req.channel(), req.statementDate()));
  }

  @RequirePermission("reconciliation:handle")
  @GetMapping("/batches/{batchId}/items")
  public ResponseEntity<Map<String, Object>> listBatchItems(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("batchId") long batchId,
      @RequestParam(value = "resultType", required = false) String resultType,
      @RequestParam(value = "limit", defaultValue = "100") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items",
        service.listBatchItems(actor.tenantId(), batchId, resultType, limit)));
  }

  @RequirePermission("reconciliation:handle")
  @GetMapping("/exceptions")
  public ResponseEntity<Map<String, Object>> listExceptions(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "severity", required = false) String severity,
      @RequestParam(value = "exceptionType", required = false) String exceptionType,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items",
        service.listExceptions(actor.tenantId(), status, severity, exceptionType, limit)));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/exceptions/{exceptionId}/resolve")
  public ResponseEntity<Map<String, Object>> resolveException(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("exceptionId") long exceptionId,
      @RequestBody ResolveExceptionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.resolveException(
        actor.tenantId(), exceptionId, req.resolutionType(), req.resolutionReason(), actor.userId()));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/five-layer/check")
  public ResponseEntity<Map<String, Object>> runFiveLayerCheck(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody FiveLayerCheckReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.runFiveLayerCheck(actor.tenantId(), req.statementDate()));
  }

  @RequirePermission("reconciliation:handle")
  @GetMapping("/agreements/{agreementId}/close-readiness")
  public ResponseEntity<Map<String, Object>> checkAgreementCloseReadiness(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.checkAgreementCloseReadiness(actor.tenantId(), agreementId));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/statements/pull")
  public ResponseEntity<Map<String, Object>> pullStatement(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody PullStatementReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.pullAndArchiveStatement(
        actor.tenantId(),
        req.channel(),
        req.merchantMode(),
        req.merchantId(),
        req.credentialRef(),
        req.statementDate()));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/payouts/check")
  public ResponseEntity<Map<String, Object>> reconcilePayouts(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody PayoutReconciliationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.reconcilePayouts(
        actor.tenantId(), req.channel(), req.statementDate(), req.localPayouts()));
  }

  @FunctionalInterface
  private interface Action<T> { T run(); }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, Action<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      if (data != null) {
        body.put("data", data);
      }
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage(), "traceId", tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "RECONCILIATION_UNAVAILABLE", "message", "Reconciliation service unavailable", "traceId", tid));
    }
  }
}
