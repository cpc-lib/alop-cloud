package com.company.alop.reservation.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.reservation.application.service.ReservationService;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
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

  @RequirePermission("asset:view")
  @GetMapping
  public ResponseEntity<Map<String, Object>> list(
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
  public ResponseEntity<Map<String, Object>> detail(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("reservationId") long reservationId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.findReservation(actor.tenantId(), reservationId)
        .orElseThrow(() -> new BusinessException(ReservationService.RESERVATION_NOT_FOUND)));
  }

  @RequirePermission("reservation:create")
  @PostMapping
  public ResponseEntity<Map<String, Object>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateReservationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createReservation(
        actor.tenantId(), req.reservationNo(), req.customerId(),
        req.quotationVersionId(), req.holdExpireAt(), req.items()));
  }

  @RequirePermission("reservation:confirm")
  @PostMapping("/{reservationId}/confirm")
  public ResponseEntity<Map<String, Object>> confirm(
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
  public ResponseEntity<Map<String, Object>> cancel(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("reservationId") long reservationId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.cancelReservation(actor.tenantId(), reservationId, version);
      return Map.of("reservationId", reservationId, "status", "CANCELLED");
    });
  }

  @RequirePermission("reservation:confirm")
  @PostMapping("/{reservationId}/release")
  public ResponseEntity<Map<String, Object>> release(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("reservationId") long reservationId,
      @RequestBody ReleaseReservationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.releaseReservation(actor.tenantId(), reservationId, req.reason(), req.version()));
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
          .body(Map.of("code", "RESERVATION_UNAVAILABLE", "message", "Reservation dependency unavailable", "traceId", tid));
    }
  }
}
