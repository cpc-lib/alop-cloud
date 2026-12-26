package cc.ivera.alop.ownersettlement.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.ownersettlement.application.service.OwnerSettlementService;
import java.math.BigDecimal;
import java.sql.SQLException;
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
@DataScope(resourceType = "OWNER_SETTLEMENT")
@RequestMapping("/api/admin/v1")
public class OwnerSettlementV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final OwnerSettlementService service;

  public OwnerSettlementV1Controller(OwnerSettlementService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreatePropertyOwnerReq(
      String ownerNo, String ownerType, String ownerName, String taxNo) {}

  public record CreateOwnerSettlementReq(
      String batchNo, long ownerId, LocalDate periodStart, LocalDate periodEnd,
      BigDecimal grossAmount, BigDecimal deductionAmount, String currency) {}

  public record PropertyOwnerListResponse(List<OwnerSettlementService.PropertyOwnerView> items) {}
  public record SettlementBatchListResponse(List<OwnerSettlementService.OwnerSettlementBatchView> items) {}
  public record ApproveBatchResponse(long batchId, String status) {}

  @RequirePermission("owner:view")
  @GetMapping("/property-owners")
  public ResponseEntity<ApiEnvelope<PropertyOwnerListResponse>> listPropertyOwners(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new PropertyOwnerListResponse(service.listPropertyOwners(actor.tenantId())));
  }

  @RequirePermission("owner:manage")
  @PostMapping("/property-owners")
  public ResponseEntity<ApiEnvelope<OwnerSettlementService.PropertyOwnerView>> createPropertyOwner(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreatePropertyOwnerReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createPropertyOwner(
        actor.tenantId(), req.ownerNo(), req.ownerType(), req.ownerName(), req.taxNo()));
  }

  @RequirePermission("owner:settlement:view")
  @GetMapping("/owner-settlements")
  public ResponseEntity<ApiEnvelope<SettlementBatchListResponse>> listSettlements(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "ownerId", required = false) Long ownerId,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new SettlementBatchListResponse(
        service.listSettlementBatches(actor.tenantId(), ownerId, status)));
  }

  @RequirePermission("owner:settlement:calculate")
  @PostMapping("/owner-settlements")
  public ResponseEntity<ApiEnvelope<OwnerSettlementService.OwnerSettlementBatchView>> createSettlement(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateOwnerSettlementReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createSettlementBatch(
        actor.tenantId(), req.batchNo(), req.ownerId(), req.periodStart(), req.periodEnd(),
        req.grossAmount(), req.deductionAmount(), req.currency()));
  }

  @RequirePermission("owner:settlement:approve")
  @PostMapping("/owner-settlements/{batchId}/approve")
  public ResponseEntity<ApiEnvelope<ApproveBatchResponse>> approve(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("batchId") long batchId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.approveBatch(actor.tenantId(), batchId, version);
      return new ApproveBatchResponse(batchId, "APPROVED");
    });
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
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("OWNER_SETTLEMENT_UNAVAILABLE", "Owner settlement dependency unavailable", tid));
    }
  }
}
