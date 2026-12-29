package cc.ivera.alop.infra.interfaces.rest;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.infra.application.service.ServiceGovernanceService;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only microservice governance observation endpoints backed by {@link ServiceGovernanceService}.
 *
 * <p>Exposes Nacos discovery topology, Dubbo 3 Triple provider registrations, and non-secret
 * Sentinel JSON rules under {@code /api/admin/v1/infra/governance/**}.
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

  @RequirePermission("audit:view")
  @GetMapping("/snapshot")
  public ResponseEntity<ApiEnvelope<ServiceGovernanceService.GovernanceSnapshot>> getSnapshot(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    return ResponseEntity.ok(ApiEnvelope.ok(governanceService.captureSnapshot(), tid));
  }

  @RequirePermission("audit:view")
  @GetMapping("/sentinel-rules")
  public ResponseEntity<ApiEnvelope<List<ServiceGovernanceService.SentinelRuleGroupItem>>> listSentinelRules(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "dataId", required = false) String dataId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    return ResponseEntity.ok(ApiEnvelope.ok(governanceService.fetchSentinelRules(dataId), tid));
  }
}
