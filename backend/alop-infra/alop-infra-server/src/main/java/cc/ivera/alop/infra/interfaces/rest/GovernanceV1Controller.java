package cc.ivera.alop.infra.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.infra.application.service.ServiceGovernanceService;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Microservice governance observation & guarded Sentinel rule tuning endpoints backed by
 * {@link ServiceGovernanceService}.
 *
 * <p>Read endpoints require {@code audit:view}; threshold mutations require {@code tenant:role:manage}
 * (least-privilege separation of duties), enforce a strict dataId allowlist + secret-pattern guard,
 * and append immutable security audit records.
 */
@RestController
@DataScope(resourceType = "INFRA")
@RequestMapping("/api/admin/v1/infra/governance")
public class GovernanceV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final ServiceGovernanceService governanceService;

  public GovernanceV1Controller(ServiceGovernanceService governanceService) {
    this.governanceService = Objects.requireNonNull(governanceService, "governanceService must not be null");
  }

  public record UpdateSentinelRuleReq(
      String resource,
      double threshold,
      Integer intervalSec,
      Integer burst,
      Integer timeWindowSec,
      Integer minRequestAmount) {}

  @RequirePermission("audit:view")
  @GetMapping("/snapshot")
  public ResponseEntity<ApiEnvelope<ServiceGovernanceService.GovernanceSnapshot>> getSnapshot(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return ResponseEntity.ok(ApiEnvelope.ok(governanceService.captureSnapshot(), tid));
  }

  @RequirePermission("audit:view")
  @GetMapping("/sentinel-rules")
  public ResponseEntity<ApiEnvelope<List<ServiceGovernanceService.SentinelRuleGroupItem>>> listSentinelRules(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "dataId", required = false) String dataId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return ResponseEntity.ok(ApiEnvelope.ok(governanceService.fetchSentinelRules(dataId), tid));
  }

  @RequirePermission("audit:view")
  @GetMapping("/audit-logs")
  public ResponseEntity<ApiEnvelope<List<ServiceGovernanceService.GovernanceAuditItem>>> listAuditLogs(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    return ResponseEntity.ok(ApiEnvelope.ok(
        governanceService.listGovernanceAuditLogs(actor.tenantId(), limit), tid));
  }

  @RequirePermission("tenant:role:manage")
  @PutMapping("/sentinel-rules/{dataId}")
  public ResponseEntity<ApiEnvelope<ServiceGovernanceService.SentinelRuleGroupItem>> updateSentinelRule(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("dataId") String dataId,
      @RequestBody UpdateSentinelRuleReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      ServiceGovernanceService.UpdateSentinelRuleCmd cmd = req == null
          ? null
          : new ServiceGovernanceService.UpdateSentinelRuleCmd(
              req.resource(), req.threshold(), req.intervalSec(),
              req.burst(), req.timeWindowSec(), req.minRequestAmount());
      ServiceGovernanceService.SentinelRuleGroupItem updated =
          governanceService.updateSentinelRuleThreshold(actor.tenantId(), actor.userId(), tid, dataId, cmd);
      return ResponseEntity.ok(ApiEnvelope.ok(updated, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
