package com.company.alop.infra.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.infra.application.service.SystemInfraService;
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

  @GetMapping("/health")
  public ResponseEntity<Map<String, Object>> health(
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    SystemInfraService.HealthProbeResult probe = service.checkHealth();
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    HttpStatus http = probe.dbReachable() ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
    return ResponseEntity.status(http)
        .body(Map.of("code", probe.dbReachable() ? "0" : "INFRA_DOWN", "message", probe.status(), "traceId", tid, "data", probe));
  }

  @RequirePermission("asset:view")
  @GetMapping("/metadata")
  public ResponseEntity<Map<String, Object>> metadata(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("tenantId", actor.tenantId(), "runtime", service.runtimeMetadata()));
  }

  @RequirePermission("tenant:role:manage")
  @PutMapping("/configs/{configKey}")
  public ResponseEntity<Map<String, Object>> upsertConfig(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("configKey") String configKey,
      @RequestBody UpsertConfigReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.upsertConfig(
        actor.tenantId(), configKey, req.configValue(), req.valueType(), req.version()));
  }

  @RequirePermission("asset:view")
  @GetMapping("/configs")
  public ResponseEntity<Map<String, Object>> listConfigs(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listConfigs(actor.tenantId()));
  }

  @RequirePermission("tenant:role:manage")
  @PostMapping("/dicts")
  public ResponseEntity<Map<String, Object>> createDict(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateDictReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createDictItem(
        actor.tenantId(), req.dictType(), req.itemCode(), req.itemLabel(), req.sortOrder()));
  }

  @RequirePermission("asset:view")
  @GetMapping("/dicts/{dictType}")
  public ResponseEntity<Map<String, Object>> listDict(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("dictType") String dictType,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listDictItems(actor.tenantId(), dictType));
  }

  @RequirePermission("tenant:role:manage")
  @PostMapping("/secrets")
  public ResponseEntity<Map<String, Object>> registerSecret(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody RegisterSecretReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.registerSecretRef(
        actor.tenantId(), req.secretKey(), req.provider(), req.vaultPath(), req.maskedPreview()));
  }

  @RequirePermission("tenant:role:manage")
  @PostMapping("/secrets/{secretKey}/rotate")
  public ResponseEntity<Map<String, Object>> rotateSecret(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("secretKey") String secretKey,
      @RequestBody RotateSecretReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.rotateSecretRef(
        actor.tenantId(), secretKey, req.newVaultPath(), req.version()));
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, SqlAction<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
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
          .body(Map.of("code", "INFRA_UNAVAILABLE", "message", "Infra dependency unavailable", "traceId", tid));
    }
  }
}
