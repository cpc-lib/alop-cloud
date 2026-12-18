package com.company.alop.ownersettlement.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.ownersettlement.application.service.OwnerSettlementService;
import java.math.BigDecimal;
import java.sql.SQLException;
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

  @RequirePermission("owner:view")
  @GetMapping("/property-owners")
  public ResponseEntity<Map<String, Object>> listPropertyOwners(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items", service.listPropertyOwners(actor.tenantId())));
  }

  @RequirePermission("owner:manage")
  @PostMapping("/property-owners")
  public ResponseEntity<Map<String, Object>> createPropertyOwner(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreatePropertyOwnerReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createPropertyOwner(
        actor.tenantId(), req.ownerNo(), req.ownerType(), req.ownerName(), req.taxNo()));
  }

  @RequirePermission("owner:settlement:view")
  @GetMapping("/owner-settlements")
  public ResponseEntity<Map<String, Object>> listSettlements(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "ownerId", required = false) Long ownerId,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items", service.listSettlementBatches(actor.tenantId(), ownerId, status)));
  }

  @RequirePermission("owner:settlement:calculate")
  @PostMapping("/owner-settlements")
  public ResponseEntity<Map<String, Object>> createSettlement(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateOwnerSettlementReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createSettlementBatch(
        actor.tenantId(), req.batchNo(), req.ownerId(), req.periodStart(), req.periodEnd(),
        req.grossAmount(), req.deductionAmount(), req.currency()));
  }

  @RequirePermission("owner:settlement:approve")
  @PostMapping("/owner-settlements/{batchId}/approve")
  public ResponseEntity<Map<String, Object>> approve(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("batchId") long batchId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.approveBatch(actor.tenantId(), batchId, version);
      return Map.of("batchId", batchId, "status", "APPROVED");
    });
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, SqlAction<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid);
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
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "OWNER_SETTLEMENT_UNAVAILABLE", "message", "Owner settlement dependency unavailable", "traceId", tid));
    }
  }
}
