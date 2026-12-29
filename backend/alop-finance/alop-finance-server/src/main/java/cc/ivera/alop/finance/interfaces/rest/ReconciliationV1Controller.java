package cc.ivera.alop.finance.interfaces.rest;

import cc.ivera.alop.finance.application.service.ReconciliationCenterService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.time.LocalDate;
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

  public record SagaDiscrepancyCheckReq(
      Integer staleThresholdMinutes,
      Integer limit) {}

  public record ItemsResponse<T>(List<T> items) {}

  @RequirePermission("reconciliation:handle")
  @GetMapping("/overview")
  public ResponseEntity<ApiEnvelope<Object>> overview(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.getOverview(actor.tenantId()));
  }

  @RequirePermission("reconciliation:handle")
  @GetMapping("/batches")
  public ResponseEntity<ApiEnvelope<ItemsResponse<?>>> listBatches(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "channel", required = false) String channel,
      @RequestParam(value = "statementDate", required = false) LocalDate statementDate,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "30") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(
        service.listBatches(actor.tenantId(), channel, statementDate, status, limit)));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/statements/import")
  public ResponseEntity<ApiEnvelope<Object>> importStatement(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody ImportStatementReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.importChannelStatement(
        actor.tenantId(), req.channel(), req.statementDate(), req.fileId(), req.items()));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/batches/execute")
  public ResponseEntity<ApiEnvelope<Object>> executeBatch(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody ExecuteBatchReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.executeReconciliationBatch(
        actor.tenantId(), req.channel(), req.statementDate()));
  }

  @RequirePermission("reconciliation:handle")
  @GetMapping("/batches/{batchId}/items")
  public ResponseEntity<ApiEnvelope<ItemsResponse<?>>> listBatchItems(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("batchId") long batchId,
      @RequestParam(value = "resultType", required = false) String resultType,
      @RequestParam(value = "limit", defaultValue = "100") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(
        service.listBatchItems(actor.tenantId(), batchId, resultType, limit)));
  }

  @RequirePermission("reconciliation:handle")
  @GetMapping("/exceptions")
  public ResponseEntity<ApiEnvelope<ItemsResponse<?>>> listExceptions(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "severity", required = false) String severity,
      @RequestParam(value = "exceptionType", required = false) String exceptionType,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(
        service.listExceptions(actor.tenantId(), status, severity, exceptionType, limit)));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/exceptions/{exceptionId}/resolve")
  public ResponseEntity<ApiEnvelope<Object>> resolveException(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("exceptionId") long exceptionId,
      @RequestBody ResolveExceptionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.resolveException(
        actor.tenantId(), exceptionId, req.resolutionType(), req.resolutionReason(), actor.userId()));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/five-layer/check")
  public ResponseEntity<ApiEnvelope<Object>> runFiveLayerCheck(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody FiveLayerCheckReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.runFiveLayerCheck(actor.tenantId(), req.statementDate()));
  }

  @RequirePermission("reconciliation:handle")
  @GetMapping("/agreements/{agreementId}/close-readiness")
  public ResponseEntity<ApiEnvelope<Object>> checkAgreementCloseReadiness(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.checkAgreementCloseReadiness(actor.tenantId(), agreementId));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/statements/pull")
  public ResponseEntity<ApiEnvelope<Object>> pullStatement(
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
  public ResponseEntity<ApiEnvelope<Object>> reconcilePayouts(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody PayoutReconciliationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.reconcilePayouts(
        actor.tenantId(), req.channel(), req.statementDate(), req.localPayouts()));
  }

  @RequirePermission("reconciliation:handle")
  @GetMapping("/saga-discrepancies")
  public ResponseEntity<ApiEnvelope<ReconciliationCenterService.SagaDiscrepancyReport>> getSagaDiscrepancies(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "staleThresholdMinutes", defaultValue = "15") int staleThresholdMinutes,
      @RequestParam(value = "limit", defaultValue = "100") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.getSagaDiscrepancyReport(
        actor.tenantId(), staleThresholdMinutes, limit));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/saga-discrepancies/check")
  public ResponseEntity<ApiEnvelope<ReconciliationCenterService.SagaDiscrepancyReport>> checkSagaDiscrepancies(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody(required = false) SagaDiscrepancyCheckReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    int staleMinutes = req != null && req.staleThresholdMinutes() != null ? req.staleThresholdMinutes() : 15;
    int limit = req != null && req.limit() != null ? req.limit() : 100;
    return execute(traceId, () -> service.reconcileSagaDiscrepancies(
        actor.tenantId(), staleMinutes, limit));
  }

  @FunctionalInterface
  private interface Action<T> { T run(); }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, Action<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("RECONCILIATION_UNAVAILABLE", "Reconciliation service unavailable", tid));
    }
  }
}
