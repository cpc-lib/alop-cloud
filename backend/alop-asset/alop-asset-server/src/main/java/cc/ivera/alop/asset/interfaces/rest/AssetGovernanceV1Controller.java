package cc.ivera.alop.asset.interfaces.rest;

import cc.ivera.alop.asset.application.service.AssetGovernanceService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.time.LocalDate;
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

  public record EncumbranceUpdatedResponse(long id, String encumbranceStatus) {}
  public record StatusUpdatedResponse(long id, String status) {}

  @RequirePermission("asset:view")
  @GetMapping("/assets/{assetId}/certificates")
  public ResponseEntity<ApiEnvelope<Object>> listCertificates(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("assetId") long assetId,
      @RequestParam(value = "resourceUnitId", required = false) Long resourceUnitId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listCertificates(actor.tenantId(), assetId, resourceUnitId));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/assets/{assetId}/certificates")
  public ResponseEntity<ApiEnvelope<Object>> addCertificate(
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
  public ResponseEntity<ApiEnvelope<EncumbranceUpdatedResponse>> updateEncumbrance(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("certId") long certId,
      @RequestBody UpdateEncumbranceReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.updateCertificateEncumbrance(actor.tenantId(), certId, req.encumbranceStatus(), req.version());
      return new EncumbranceUpdatedResponse(certId, req.encumbranceStatus());
    });
  }

  @RequirePermission("asset:edit")
  @PostMapping("/assets/certificates/{certId}/archive")
  public ResponseEntity<ApiEnvelope<StatusUpdatedResponse>> archiveCertificate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("certId") long certId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.archiveCertificate(actor.tenantId(), certId, version);
      return new StatusUpdatedResponse(certId, "ARCHIVED");
    });
  }

  @RequirePermission("asset:view")
  @GetMapping("/assets/certificates/expiring")
  public ResponseEntity<ApiEnvelope<Object>> listExpiringCertificates(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "withinDays", defaultValue = "90") int withinDays,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listExpiringCertificates(actor.tenantId(), withinDays));
  }

  @RequirePermission("asset:view")
  @GetMapping("/assets/{assetId}/ownership-units")
  public ResponseEntity<ApiEnvelope<Object>> listOwnershipUnits(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("assetId") long assetId,
      @RequestParam(value = "resourceUnitId", required = false) Long resourceUnitId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listOwnershipUnits(actor.tenantId(), assetId, resourceUnitId));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/assets/{assetId}/ownership-units")
  public ResponseEntity<ApiEnvelope<Object>> addOwnershipUnit(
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
  public ResponseEntity<ApiEnvelope<StatusUpdatedResponse>> deactivateOwnershipUnit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("ownershipId") long ownershipId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.deactivateOwnershipUnit(actor.tenantId(), ownershipId, version);
      return new StatusUpdatedResponse(ownershipId, "INACTIVE");
    });
  }

  @FunctionalInterface
  private interface Action<T> {
    T run();
  }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, Action<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("ASSET_GOVERNANCE_UNAVAILABLE", "Certificate/ownership service unavailable", tid));
    }
  }
}
