package cc.ivera.alop.infra.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.infra.application.service.SystemInfraService;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "INFRA")
@RequestMapping("/api/admin/v1/infra")
public class InfraV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final SystemInfraService service;

  public InfraV1Controller(SystemInfraService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record UpsertConfigReq(String configValue, String valueType, Integer version) {}
  public record CreateDictReq(String dictType, String itemCode, String itemLabel, int sortOrder) {}
  public record RegisterSecretReq(String secretKey, String provider, String vaultPath, String maskedPreview) {}
  public record RotateSecretReq(String newVaultPath, int version) {}

  public record MetadataResponse(long tenantId, SystemInfraService.RuntimeMetadata runtime) {}

  @GetMapping("/health")
  public ResponseEntity<ApiEnvelope<SystemInfraService.HealthProbeResult>> health(
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    SystemInfraService.HealthProbeResult probe = service.checkHealth();
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    HttpStatus http = probe.dbReachable() ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
    return ResponseEntity.status(http)
        .body(new ApiEnvelope<>(probe.dbReachable() ? "0" : "INFRA_DOWN", probe.status(), probe, tid));
  }

  @RequirePermission("asset:view")
  @GetMapping("/metadata")
  public ResponseEntity<ApiEnvelope<MetadataResponse>> metadata(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new MetadataResponse(actor.tenantId(), service.runtimeMetadata()));
  }

  @RequirePermission("tenant:role:manage")
  @PutMapping("/configs/{configKey}")
  public ResponseEntity<ApiEnvelope<SystemInfraService.ConfigEntry>> upsertConfig(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("configKey") String configKey,
      @RequestBody UpsertConfigReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.upsertConfig(
        actor.tenantId(), configKey, req.configValue(), req.valueType(), req.version()));
  }

  @RequirePermission("asset:view")
  @GetMapping("/configs")
  public ResponseEntity<ApiEnvelope<List<SystemInfraService.ConfigEntry>>> listConfigs(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listConfigs(actor.tenantId()));
  }

  @RequirePermission("tenant:role:manage")
  @PostMapping("/dicts")
  public ResponseEntity<ApiEnvelope<SystemInfraService.DictItem>> createDict(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateDictReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createDictItem(
        actor.tenantId(), req.dictType(), req.itemCode(), req.itemLabel(), req.sortOrder()));
  }

  @RequirePermission("asset:view")
  @GetMapping("/dicts/{dictType}")
  public ResponseEntity<ApiEnvelope<List<SystemInfraService.DictItem>>> listDict(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("dictType") String dictType,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listDictItems(actor.tenantId(), dictType));
  }

  @RequirePermission("tenant:role:manage")
  @PostMapping("/secrets")
  public ResponseEntity<ApiEnvelope<SystemInfraService.SecretRefRecord>> registerSecret(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody RegisterSecretReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.registerSecretRef(
        actor.tenantId(), req.secretKey(), req.provider(), req.vaultPath(), req.maskedPreview()));
  }

  @RequirePermission("tenant:role:manage")
  @PostMapping("/secrets/{secretKey}/rotate")
  public ResponseEntity<ApiEnvelope<SystemInfraService.SecretRefRecord>> rotateSecret(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("secretKey") String secretKey,
      @RequestBody RotateSecretReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.rotateSecretRef(
        actor.tenantId(), secretKey, req.newVaultPath(), req.version()));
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
          .body(ApiEnvelope.error("INFRA_UNAVAILABLE", "Infra dependency unavailable", tid));
    }
  }
}
