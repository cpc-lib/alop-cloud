package com.company.alop.asset.interfaces.rest;

import com.company.alop.asset.application.service.UtilityParkingService;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Utility meter, meter reading, and parking profile REST endpoints (utility-parking.yaml). */
@RestController
@RequestMapping("/api/admin/v1")
@DataScope(resourceType = "ASSET")
public class UtilityParkingV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final UtilityParkingService service;

  public UtilityParkingV1Controller(UtilityParkingService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record RegisterMeterReq(
      String meterNo, String utilityType, String unitCode, String meterScope,
      String readingMode, BigDecimal multiplier, String serialNo) {}
  public record BindMeterReq(
      Long assetId, Long spaceId, Long resourceUnitId, String allocationMethod,
      BigDecimal allocationRatio, Instant effectiveFrom, Instant effectiveTo) {}
  public record SubmitReadingReq(
      Instant periodStart, Instant periodEnd, BigDecimal previousReading, BigDecimal currentReading,
      String sourceType, Long evidenceFileId, Long handoverOrderId) {}
  public record CorrectReadingReq(
      BigDecimal previousReading, BigDecimal currentReading, String reason, Long evidenceFileId) {}
  public record ParkingProfileReq(
      String parkingNo, String zone, String floorNo, String parkingType,
      Boolean indoor, Boolean chargingSupported, Long chargerMeterId, String vehicleSizeLimit) {}

  @RequirePermission("utility:meter:manage")
  @PostMapping("/utility-meters")
  public ResponseEntity<Map<String, Object>> registerMeter(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody RegisterMeterReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.registerMeter(
        actor.tenantId(), req.meterNo(), req.utilityType(), req.unitCode(),
        req.meterScope(), req.readingMode(), req.multiplier(), req.serialNo()));
  }

  @RequirePermission("utility:meter:manage")
  @PostMapping("/utility-meters/{meterId}/bindings")
  public ResponseEntity<Map<String, Object>> bindMeter(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("meterId") long meterId,
      @RequestBody BindMeterReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.bindMeter(
        actor.tenantId(), meterId, req.assetId(), req.spaceId(), req.resourceUnitId(),
        req.allocationMethod(), req.allocationRatio(), req.effectiveFrom(), req.effectiveTo()));
  }

  @RequirePermission("utility:reading:submit")
  @PostMapping("/utility-meters/{meterId}/readings")
  public ResponseEntity<Map<String, Object>> submitReading(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("meterId") long meterId,
      @RequestBody SubmitReadingReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.submitReading(
        actor.tenantId(), meterId, req.periodStart(), req.periodEnd(),
        req.previousReading(), req.currentReading(), req.sourceType(),
        req.evidenceFileId(), req.handoverOrderId(), actor.userId()));
  }

  @RequirePermission("utility:reading:verify")
  @PostMapping("/utility-readings/{readingId}/verify")
  public ResponseEntity<Map<String, Object>> verifyReading(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("readingId") long readingId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.verifyReading(actor.tenantId(), readingId, actor.userId()));
  }

  @RequirePermission("utility:reading:correct")
  @PostMapping("/utility-readings/{readingId}/correct")
  public ResponseEntity<Map<String, Object>> correctReading(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("readingId") long readingId,
      @RequestBody CorrectReadingReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.correctReading(
        actor.tenantId(), readingId, req.previousReading(), req.currentReading(),
        req.evidenceFileId(), actor.userId()));
  }

  @RequirePermission("parking:manage")
  @PutMapping("/resources/{resourceId}/parking-profile")
  public ResponseEntity<Map<String, Object>> upsertParkingProfile(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceId") long resourceId,
      @RequestBody ParkingProfileReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    boolean indoor = req.indoor() == null || req.indoor();
    boolean charging = Boolean.TRUE.equals(req.chargingSupported());
    return execute(traceId, () -> service.upsertParkingProfile(
        actor.tenantId(), resourceId, req.parkingNo(), req.zone(), req.floorNo(),
        req.parkingType(), indoor, charging, req.chargerMeterId(), req.vehicleSizeLimit()));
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
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "UTILITY_UNAVAILABLE", "message", "Utility parking dependency unavailable", "traceId", tid));
    }
  }
}
