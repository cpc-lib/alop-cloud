package cc.ivera.alop.reservation.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.reservation.application.service.ReservationService;
import java.sql.SQLException;
import java.time.Instant;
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
@DataScope(resourceType = "RESERVATION")
@RequestMapping("/api/admin/v1/reservations")
public class ReservationV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final ReservationService service;

  public ReservationV1Controller(ReservationService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreateReservationReq(
      String reservationNo, long customerId, long quotationVersionId,
      Instant holdExpireAt, List<ReservationService.ReservationItemCmd> items) {}

  public record ConfirmReservationReq(Long paymentOrderId, Integer version) {}

  public record ReleaseReservationReq(String reason, Integer version) {}

  public record CancelResponse(long reservationId, String status) {}

  @RequirePermission("asset:view")
  @GetMapping
  public ResponseEntity<ApiEnvelope<ReservationService.ReservationPage>> list(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "customerId", required = false) Long customerId,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "pageNo", defaultValue = "1") int pageNo,
      @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listReservations(actor.tenantId(), customerId, status, pageNo, pageSize));
  }

  @RequirePermission("asset:view")
  @GetMapping("/{reservationId}")
  public ResponseEntity<ApiEnvelope<ReservationService.ReservationDetail>> detail(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("reservationId") long reservationId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.findReservation(actor.tenantId(), reservationId)
        .orElseThrow(() -> new BusinessException(ReservationService.RESERVATION_NOT_FOUND)));
  }

  @RequirePermission("reservation:create")
  @PostMapping
  public ResponseEntity<ApiEnvelope<ReservationService.ReservationResult>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateReservationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createReservation(
        actor.tenantId(), req.reservationNo(), req.customerId(),
        req.quotationVersionId(), req.holdExpireAt(), req.items()));
  }

  @RequirePermission("reservation:confirm")
  @PostMapping("/{reservationId}/confirm")
  public ResponseEntity<ApiEnvelope<ReservationService.ReservationResult>> confirm(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("reservationId") long reservationId,
      @RequestBody(required = false) ConfirmReservationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    Long paymentOrderId = req != null ? req.paymentOrderId() : null;
    Integer version = req != null ? req.version() : null;
    return execute(traceId, () -> service.confirmReservation(actor.tenantId(), reservationId, paymentOrderId, version));
  }

  @RequirePermission("reservation:confirm")
  @PostMapping("/{reservationId}/cancel")
  public ResponseEntity<ApiEnvelope<CancelResponse>> cancel(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("reservationId") long reservationId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.cancelReservation(actor.tenantId(), reservationId, version);
      return new CancelResponse(reservationId, "CANCELLED");
    });
  }

  @RequirePermission("reservation:confirm")
  @PostMapping("/{reservationId}/release")
  public ResponseEntity<ApiEnvelope<ReservationService.ReservationResult>> release(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("reservationId") long reservationId,
      @RequestBody ReleaseReservationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.releaseReservation(actor.tenantId(), reservationId, req.reason(), req.version()));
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
          .body(ApiEnvelope.error("RESERVATION_UNAVAILABLE", "Reservation dependency unavailable", tid));
    }
  }
}
