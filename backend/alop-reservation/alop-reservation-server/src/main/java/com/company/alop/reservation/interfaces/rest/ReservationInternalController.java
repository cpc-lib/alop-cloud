package com.company.alop.reservation.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.reservation.application.service.ReservationService;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Internal service-to-service endpoints for reservation commit & expiry transitions. */
@RestController
@RequestMapping("/internal/v1/reservations")
public class ReservationInternalController {

  private final ReservationService service;

  public ReservationInternalController(ReservationService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CommitReservationReq(long agreementId, String requestId, Integer version) {}

  public record ExpireReservationReq(String requestId, Integer version) {}

  @PostMapping("/{reservationId}/commit")
  public ResponseEntity<Map<String, Object>> commit(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("reservationId") long reservationId,
      @RequestBody CommitReservationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.commitReservation(
        tenantId, reservationId, req.agreementId(), req.requestId(), req.version()));
  }

  @PostMapping("/{reservationId}/expire")
  public ResponseEntity<Map<String, Object>> expire(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("reservationId") long reservationId,
      @RequestBody ExpireReservationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.expireReservation(
        tenantId, reservationId, req.requestId(), req.version()));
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
          .body(Map.of("code", "RESERVATION_UNAVAILABLE", "message", "Reservation dependency unavailable", "traceId", tid));
    }
  }
}
