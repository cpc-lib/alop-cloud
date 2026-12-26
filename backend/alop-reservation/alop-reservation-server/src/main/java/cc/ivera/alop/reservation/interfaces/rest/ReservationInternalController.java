package cc.ivera.alop.reservation.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.reservation.application.service.ReservationService;
import java.sql.SQLException;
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
  public ResponseEntity<ApiEnvelope<ReservationService.ReservationResult>> commit(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("reservationId") long reservationId,
      @RequestBody CommitReservationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.commitReservation(
        tenantId, reservationId, req.agreementId(), req.requestId(), req.version()));
  }

  @PostMapping("/{reservationId}/expire")
  public ResponseEntity<ApiEnvelope<ReservationService.ReservationResult>> expire(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("reservationId") long reservationId,
      @RequestBody ExpireReservationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.expireReservation(
        tenantId, reservationId, req.requestId(), req.version()));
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
          .body(ApiEnvelope.error("RESERVATION_UNAVAILABLE", "Reservation dependency unavailable", tid));
    }
  }
}
