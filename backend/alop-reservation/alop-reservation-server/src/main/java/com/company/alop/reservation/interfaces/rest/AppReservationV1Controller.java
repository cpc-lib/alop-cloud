package com.company.alop.reservation.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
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
import org.springframework.web.bind.annotation.RestController;

/** Customer-facing app-portal reservation endpoints (/api/app/v1/reservations/**). */
@RestController
@RequestMapping("/api/app/v1/reservations")
public class AppReservationV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final ReservationService service;

  public AppReservationV1Controller(ReservationService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record AppCreateReservationReq(
      String reservationNo, Long customerId, long quotationVersionId,
      Integer holdMinutes, List<ReservationService.ReservationItemCmd> items) {}

  public record AppCancelReq(String reason, Integer version) {}

  @PostMapping
  public ResponseEntity<Map<String, Object>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody AppCreateReservationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    long tenantId = actor.tenantId();
    long customerId = actor.userId();
    int mins = req.holdMinutes() != null ? Math.max(1, req.holdMinutes()) : 1440;
    Instant expireAt = Instant.now().plusSeconds(mins * 60L);
    String resNo = (req.reservationNo() != null && !req.reservationNo().isBlank())
        ? req.reservationNo().trim() : "RES-" + System.currentTimeMillis();
    return execute(traceId, () -> service.createReservation(
        tenantId, resNo, customerId, req.quotationVersionId(), expireAt, req.items()));
  }

  @GetMapping("/me")
  public ResponseEntity<Map<String, Object>> listMine(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    long tenantId = actor.tenantId();
    return execute(traceId, () -> service.listReservations(tenantId, actor.userId(), null, 1, 50).items());
  }

  @PostMapping("/{reservationId}/cancel")
  public ResponseEntity<Map<String, Object>> cancelMine(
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
            .body(Map.of("code", "RESERVATION_NOT_FOUND", "message", "Reservation not found", "traceId", tid));
      }
      service.cancelReservation(tenantId, reservationId, version);
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid,
          "data", Map.of("reservationId", reservationId, "status", "CANCELLED")));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "RESERVATION_UNAVAILABLE", "message", "App reservation unavailable", "traceId", tid));
    }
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
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "RESERVATION_UNAVAILABLE", "message", "App reservation unavailable", "traceId", tid));
    }
  }
}
