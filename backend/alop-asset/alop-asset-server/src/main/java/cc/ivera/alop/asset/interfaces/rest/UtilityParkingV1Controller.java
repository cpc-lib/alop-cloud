package cc.ivera.alop.asset.interfaces.rest;

import cc.ivera.alop.asset.application.service.UtilityParkingService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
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
  public ResponseEntity<ApiEnvelope<UtilityParkingService.MeterView>> registerMeter(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody RegisterMeterReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.registerMeter(
        actor.tenantId(), req.meterNo(), req.utilityType(), req.unitCode(),
        req.meterScope(), req.readingMode(), req.multiplier(), req.serialNo()));
  }

  @RequirePermission("utility:meter:manage")
  @PostMapping("/utility-meters/{meterId}/bindings")
  public ResponseEntity<ApiEnvelope<UtilityParkingService.MeterBindingView>> bindMeter(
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
  public ResponseEntity<ApiEnvelope<UtilityParkingService.MeterReadingView>> submitReading(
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
  public ResponseEntity<ApiEnvelope<UtilityParkingService.MeterReadingView>> verifyReading(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("readingId") long readingId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.verifyReading(actor.tenantId(), readingId, actor.userId()));
  }

  @RequirePermission("utility:reading:correct")
  @PostMapping("/utility-readings/{readingId}/correct")
  public ResponseEntity<ApiEnvelope<UtilityParkingService.MeterReadingView>> correctReading(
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
  public ResponseEntity<ApiEnvelope<UtilityParkingService.ParkingProfileView>> upsertParkingProfile(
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
          .body(ApiEnvelope.error("UTILITY_UNAVAILABLE", "Utility parking dependency unavailable", tid));
    }
  }
}
