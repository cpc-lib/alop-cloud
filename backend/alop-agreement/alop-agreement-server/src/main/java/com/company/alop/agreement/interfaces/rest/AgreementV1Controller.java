package com.company.alop.agreement.interfaces.rest;

import com.company.alop.agreement.application.service.AgreementExtensionsService;
import com.company.alop.agreement.application.service.AgreementLifecycleService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@DataScope(resourceType = "AGREEMENT")
@RequestMapping("/api/admin/v1")
public class AgreementV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final AgreementLifecycleService service;
  private final AgreementExtensionsService extensionsService;

  public AgreementV1Controller(
      AgreementLifecycleService service, AgreementExtensionsService extensionsService) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.extensionsService = Objects.requireNonNull(extensionsService, "extensionsService must not be null");
  }

  public record CreateAgreementReq(
      String agreementNo, String agreementType, long customerId, long quotationVersionId,
      long reservationId, Instant startTime, Instant endTime, String currency,
      BigDecimal totalAmount, BigDecimal depositAmount) {}
  public record SignAgreementReq(int version, String requestId) {}
  public record AddPartyReq(
      String partyRole, String partyType, Long customerId, Long organizationId,
      String legalNameSnapshot, String taxNoSnapshot, String contactNameSnapshot,
      String emailSnapshot, Instant effectiveFrom) {}
  public record ReasonVersionReq(String reason, int version) {}
  public record CreateTransferReq(
      long agreementId, long fromResourceUnitId, long toResourceUnitId,
      Instant requestedEffectiveAt, String reasonType, String reason) {}
  public record ParkingVehicleBindingReq(
      long agreementItemId, long parkingResourceId, long vehicleId,
      Instant effectiveFrom, Instant effectiveTo) {}

  @RequirePermission("agreement:create")
  @PostMapping("/agreements")
  public ResponseEntity<Map<String, Object>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateAgreementReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createDraft(
        actor.tenantId(), req.agreementNo(), req.agreementType(), req.customerId(),
        req.quotationVersionId(), req.reservationId(), req.startTime(), req.endTime(),
        req.currency(), req.totalAmount(), req.depositAmount()));
  }

  @RequirePermission("agreement:approve")
  @PostMapping("/agreements/{agreementId}/submit")
  public ResponseEntity<Map<String, Object>> submit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.submit(actor.tenantId(), agreementId, version);
      return Map.of("agreementId", agreementId, "status", "SUBMITTED");
    });
  }

  @RequirePermission("agreement:sign")
  @PostMapping("/agreements/{agreementId}/sign")
  public ResponseEntity<Map<String, Object>> sign(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestBody SignAgreementReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.sign(actor.tenantId(), agreementId, req.version(),
          req.requestId() != null ? req.requestId() : UUID.randomUUID().toString());
      return Map.of("agreementId", agreementId, "status", "SIGNED");
    });
  }

  @RequirePermission("agreement:terminate")
  @PostMapping("/agreements/{agreementId}/terminate")
  public ResponseEntity<Map<String, Object>> terminate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.requestTermination(actor.tenantId(), agreementId, version);
      return Map.of("agreementId", agreementId, "status", "TERMINATING");
    });
  }

  @RequirePermission("agreement:terminate")
  @PostMapping("/agreements/{agreementId}/close")
  public ResponseEntity<Map<String, Object>> close(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.close(actor.tenantId(), agreementId, version);
      return Map.of("agreementId", agreementId, "status", "CLOSED");
    });
  }

  @RequirePermission("agreement:party:view")
  @GetMapping("/agreements/{agreementId}/parties")
  public ResponseEntity<Map<String, Object>> listParties(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items", extensionsService.listParties(actor.tenantId(), agreementId)));
  }

  @RequirePermission("agreement:party:manage")
  @PostMapping("/agreements/{agreementId}/parties")
  public ResponseEntity<Map<String, Object>> addParty(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestBody AddPartyReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> extensionsService.addParty(
        actor.tenantId(), agreementId, req.partyRole(), req.partyType(), req.customerId(),
        req.organizationId(), req.legalNameSnapshot(), req.taxNoSnapshot(),
        req.contactNameSnapshot(), req.emailSnapshot(), req.effectiveFrom(), actor.userId()));
  }

  @RequirePermission("agreement:party:view")
  @GetMapping("/agreements/{agreementId}/party-changes")
  public ResponseEntity<Map<String, Object>> listPartyChanges(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items", extensionsService.listPartyChanges(actor.tenantId(), agreementId)));
  }

  @RequirePermission("agreement:party:change")
  @DeleteMapping("/agreements/{agreementId}/parties/{partyId}")
  public ResponseEntity<Map<String, Object>> removeParty(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @PathVariable("partyId") long partyId,
      @RequestBody(required = false) ReasonVersionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    int version = req != null ? req.version() : 0;
    return execute(traceId, () -> extensionsService.removeParty(
        actor.tenantId(), agreementId, partyId, version, actor.userId()));
  }

  @RequirePermission("agreement:resource-transfer:create")
  @GetMapping("/resource-transfers")
  public ResponseEntity<Map<String, Object>> listTransfers(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "agreementId", required = false) Long agreementId,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items",
        extensionsService.listResourceTransfers(actor.tenantId(), agreementId, status)));
  }

  @RequirePermission("agreement:resource-transfer:create")
  @PostMapping("/resource-transfers")
  public ResponseEntity<Map<String, Object>> createTransfer(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateTransferReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> extensionsService.createResourceTransfer(
        actor.tenantId(), req.agreementId(), req.fromResourceUnitId(), req.toResourceUnitId(),
        req.requestedEffectiveAt(), req.reasonType(), req.reason(), actor.userId()));
  }

  @RequirePermission("agreement:resource-transfer:approve")
  @PostMapping("/resource-transfers/{transferId}/submit")
  public ResponseEntity<Map<String, Object>> submitTransfer(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("transferId") long transferId,
      @RequestBody(required = false) ReasonVersionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String reason = req != null ? req.reason() : null;
    int version = req != null ? req.version() : 0;
    return execute(traceId, () -> extensionsService.submitResourceTransfer(
        actor.tenantId(), transferId, reason, version, actor.userId()));
  }

  @RequirePermission("parking:vehicle:bind")
  @PostMapping("/agreements/{agreementId}/parking-vehicle-bindings")
  public ResponseEntity<Map<String, Object>> bindParkingVehicle(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestBody ParkingVehicleBindingReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> extensionsService.bindParkingVehicle(
        actor.tenantId(), agreementId, req.agreementItemId(), req.parkingResourceId(),
        req.vehicleId(), req.effectiveFrom(), req.effectiveTo(), actor.userId()));
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, SqlAction<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      if (data != null) body.put("data", data);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "AGREEMENT_UNAVAILABLE", "message", "Agreement dependency unavailable", "traceId", tid));
    }
  }
}
