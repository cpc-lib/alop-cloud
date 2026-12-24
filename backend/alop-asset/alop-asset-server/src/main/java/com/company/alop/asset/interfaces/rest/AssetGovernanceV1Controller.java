package com.company.alop.asset.interfaces.rest;

import com.company.alop.asset.application.service.AssetGovernanceService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.time.LocalDate;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin REST endpoints for asset certificates and ownership units
 * (docs/architecture/ASSET-CERTIFICATE-AND-OWNERSHIP-DESIGN.md).
 */
@RestController
@RequestMapping("/api/admin/v1")
@DataScope(resourceType = "ASSET")
public class AssetGovernanceV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final AssetGovernanceService service;

  public AssetGovernanceV1Controller(AssetGovernanceService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record AddCertificateReq(
      Long resourceUnitId,
      String certType,
      String certNo,
      String ownerUnitName,
      String issuingAuthority,
      BigDecimal certArea,
      String usageType,
      LocalDate issuedDate,
      LocalDate expireDate,
      String encumbranceStatus,
      Long fileId,
      String remark) {}

  public record UpdateEncumbranceReq(String encumbranceStatus, int version) {}

  public record AddOwnershipUnitReq(
      Long resourceUnitId,
      String ownerRefType,
      Long ownerRefId,
      String ownerUnitName,
      String ownerCreditCode,
      BigDecimal ownershipRatio,
      Boolean isPrimary,
      LocalDate effectiveFrom,
      LocalDate effectiveTo) {}

  @RequirePermission("asset:view")
  @GetMapping("/assets/{assetId}/certificates")
  public ResponseEntity<Map<String, Object>> listCertificates(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("assetId") long assetId,
      @RequestParam(value = "resourceUnitId", required = false) Long resourceUnitId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listCertificates(actor.tenantId(), assetId, resourceUnitId));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/assets/{assetId}/certificates")
  public ResponseEntity<Map<String, Object>> addCertificate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("assetId") long assetId,
      @RequestBody AddCertificateReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.addCertificate(actor.tenantId(),
        new AssetGovernanceService.CreateCertificateCmd(
            assetId, req.resourceUnitId(), req.certType(), req.certNo(),
            req.ownerUnitName(), req.issuingAuthority(), req.certArea(), req.usageType(),
            req.issuedDate(), req.expireDate(), req.encumbranceStatus(), req.fileId(), req.remark())));
  }

  @RequirePermission("asset:edit")
  @PutMapping("/assets/certificates/{certId}/encumbrance")
  public ResponseEntity<Map<String, Object>> updateEncumbrance(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("certId") long certId,
      @RequestBody UpdateEncumbranceReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.updateCertificateEncumbrance(actor.tenantId(), certId, req.encumbranceStatus(), req.version());
      return Map.of("id", certId, "encumbranceStatus", req.encumbranceStatus());
    });
  }

  @RequirePermission("asset:edit")
  @PostMapping("/assets/certificates/{certId}/archive")
  public ResponseEntity<Map<String, Object>> archiveCertificate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("certId") long certId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.archiveCertificate(actor.tenantId(), certId, version);
      return Map.of("id", certId, "status", "ARCHIVED");
    });
  }

  @RequirePermission("asset:view")
  @GetMapping("/assets/certificates/expiring")
  public ResponseEntity<Map<String, Object>> listExpiringCertificates(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "withinDays", defaultValue = "90") int withinDays,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listExpiringCertificates(actor.tenantId(), withinDays));
  }

  @RequirePermission("asset:view")
  @GetMapping("/assets/{assetId}/ownership-units")
  public ResponseEntity<Map<String, Object>> listOwnershipUnits(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("assetId") long assetId,
      @RequestParam(value = "resourceUnitId", required = false) Long resourceUnitId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listOwnershipUnits(actor.tenantId(), assetId, resourceUnitId));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/assets/{assetId}/ownership-units")
  public ResponseEntity<Map<String, Object>> addOwnershipUnit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("assetId") long assetId,
      @RequestBody AddOwnershipUnitReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.addOwnershipUnit(actor.tenantId(),
        new AssetGovernanceService.CreateOwnershipUnitCmd(
            assetId, req.resourceUnitId(), req.ownerRefType(), req.ownerRefId(),
            req.ownerUnitName(), req.ownerCreditCode(), req.ownershipRatio(),
            req.isPrimary() == null || req.isPrimary(),
            req.effectiveFrom(), req.effectiveTo())));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/assets/ownership-units/{ownershipId}/deactivate")
  public ResponseEntity<Map<String, Object>> deactivateOwnershipUnit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("ownershipId") long ownershipId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.deactivateOwnershipUnit(actor.tenantId(), ownershipId, version);
      return Map.of("id", ownershipId, "status", "INACTIVE");
    });
  }

  @FunctionalInterface
  private interface Action<T> {
    T run();
  }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, Action<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      body.put("data", data);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "ASSET_GOVERNANCE_UNAVAILABLE", "message", "Certificate/ownership service unavailable", "traceId", tid));
    }
  }
}
