package cc.ivera.alop.reservation.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.reservation.application.service.ReservationService;
import cc.ivera.alop.reservation.infrastructure.client.AssetVerificationClient;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Customer-facing app-portal reservation endpoints (/api/app/v1/reservations/**). */
@RestController
@RequestMapping("/api/app/v1/reservations")
public class AppReservationV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";
  public static final int DEFAULT_HOLD_MINUTES = 30;
  public static final int MAX_HOLD_MINUTES = 1440;

  private final ReservationService service;
  private final AssetVerificationClient assetVerificationClient;

  public AppReservationV1Controller(ReservationService service) {
    this(service, AssetVerificationClient.failClosed());
  }

  @Autowired
  public AppReservationV1Controller(ReservationService service, AssetVerificationClient assetVerificationClient) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.assetVerificationClient = Objects.requireNonNull(
        assetVerificationClient, "assetVerificationClient must not be null");
  }

  public record AppCreateReservationReq(
      String reservationNo, Long customerId, long quotationVersionId,
      Integer holdMinutes, List<ReservationService.ReservationItemCmd> items) {}

  public record AppCancelReq(String reason, Integer version) {}

  public record CancelResponse(long reservationId, String status) {}

  @PostMapping
  public ResponseEntity<ApiEnvelope<ReservationService.ReservationResult>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody AppCreateReservationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    if (req == null || req.items() == null || req.items().isEmpty()) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_REQUEST", "items must not be empty", tid));
    }
    int mins = req.holdMinutes() != null ? req.holdMinutes() : DEFAULT_HOLD_MINUTES;
    if (mins <= 0 || mins > MAX_HOLD_MINUTES) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_REQUEST",
              "holdMinutes must be between 1 and " + MAX_HOLD_MINUTES, tid));
    }
    // Never trust client-supplied quotedPrice or conflictPeerResourceIds on the C-end portal.
    // Validate items against alop-asset to obtain authoritative offering pricing, active conflict-group
    // peers, resource status, and renovation guards (fail-closed 503 if alop-asset is unavailable).
    List<ReservationService.ReservationItemCmd> requestedItems = new java.util.ArrayList<>(req.items().size());
    for (ReservationService.ReservationItemCmd item : req.items()) {
      if (item == null || item.resourceUnitId() <= 0 || item.offeringId() <= 0
          || item.startTime() == null || item.endTime() == null
          || !item.endTime().isAfter(item.startTime())) {
        return ResponseEntity.badRequest()
            .body(ApiEnvelope.error("INVALID_REQUEST",
                "Each item requires positive resourceUnitId, offeringId and valid [startTime, endTime) window",
                tid));
      }
      requestedItems.add(new ReservationService.ReservationItemCmd(
          item.resourceUnitId(), item.offeringId(), item.startTime(), item.endTime(),
          java.math.BigDecimal.ZERO, java.util.Set.of()));
    }
    long tenantId = actor.tenantId();
    long customerId = actor.userId();
    Instant expireAt = Instant.now().plusSeconds(mins * 60L);
    String resNo = (req.reservationNo() != null && !req.reservationNo().isBlank())
        ? req.reservationNo().trim()
        : "RES-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
    return execute(tid, () -> {
      List<ReservationService.ReservationItemCmd> verifiedItems =
          assetVerificationClient.verifyAndEnrich(tenantId, requestedItems);
      return service.createReservation(
          tenantId, resNo, customerId, req.quotationVersionId(), expireAt, verifiedItems);
    });
  }

  @GetMapping("/me")
  public ResponseEntity<ApiEnvelope<List<ReservationService.ReservationSummary>>> listMine(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    long tenantId = actor.tenantId();
    return execute(traceId, () -> service.listReservations(tenantId, actor.userId(), null, 1, 50).items());
  }

  @PostMapping("/{reservationId}/cancel")
  public ResponseEntity<ApiEnvelope<CancelResponse>> cancelMine(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("reservationId") long reservationId,
      @RequestBody(required = false) AppCancelReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    long tenantId = actor.tenantId();
    int version = (req != null && req.version() != null) ? req.version() : 0;
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      ReservationService.ReservationDetail detail = service.findReservation(tenantId, reservationId).orElse(null);
      if (detail == null || detail.reservation().customerId() != actor.userId()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("RESERVATION_NOT_FOUND", "Reservation not found", tid));
      }
      service.cancelReservation(tenantId, reservationId, version);
      return ResponseEntity.ok(ApiEnvelope.ok(new CancelResponse(reservationId, "CANCELLED"), tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("RESERVATION_UNAVAILABLE", "App reservation unavailable", tid));
    }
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
          .body(ApiEnvelope.error("RESERVATION_UNAVAILABLE", "App reservation unavailable", tid));
    }
  }
}
