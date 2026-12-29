package cc.ivera.alop.reservation.interfaces.rpc;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.reservation.api.rpc.ReservationCommitRpcService;
import cc.ivera.alop.reservation.application.service.ReservationService;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import org.apache.dubbo.config.annotation.DubboService;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Dubbo 3 Triple provider exposing {@link ReservationCommitRpcService} over {@code alop-reservation}.
 */
@DubboService(version = "1.0.0", group = "alop")
public class ReservationCommitRpcServiceImpl implements ReservationCommitRpcService {

  private final ReservationService service;

  @Autowired
  public ReservationCommitRpcServiceImpl(ReservationService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  @Override
  public ReservationCommitReply commitReservation(CommitReservationRequest req) {
    if (req == null || req.tenantId() <= 0 || req.reservationId() <= 0) {
      return ReservationCommitReply.failure(400, "INVALID_ARGUMENT", "tenantId and reservationId must be positive");
    }
    try {
      ReservationService.ReservationResult res = service.commitReservation(
          req.tenantId(), req.reservationId(), req.agreementId(), req.requestId(), req.expectedVersion());
      return ReservationCommitReply.success(res.reservationId(), res.reservationNo(), res.status());
    } catch (BusinessException ex) {
      return ReservationCommitReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (IllegalArgumentException ex) {
      return ReservationCommitReply.failure(400, "INVALID_ARGUMENT", ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return ReservationCommitReply.failure(503, "RESERVATION_UNAVAILABLE", "Reservation commit unavailable");
    }
  }

  @Override
  public ReservationCommitReply queryReservationStatus(long tenantId, long reservationId) {
    if (tenantId <= 0 || reservationId <= 0) {
      return ReservationCommitReply.failure(400, "INVALID_ARGUMENT", "tenantId and reservationId must be positive");
    }
    try {
      Optional<ReservationService.ReservationDetail> found = service.findReservation(tenantId, reservationId);
      if (found.isEmpty()) {
        return ReservationCommitReply.failure(404, "RESERVATION_NOT_FOUND", "Reservation not found");
      }
      ReservationService.ReservationSummary s = found.get().reservation();
      return ReservationCommitReply.success(s.reservationId(), s.reservationNo(), s.status());
    } catch (BusinessException ex) {
      return ReservationCommitReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return ReservationCommitReply.failure(503, "RESERVATION_UNAVAILABLE", "Reservation lookup unavailable");
    }
  }

  @Override
  public ReservationCommitReply releaseReservation(ReleaseReservationRequest req) {
    if (req == null || req.tenantId() <= 0 || req.reservationId() <= 0) {
      return ReservationCommitReply.failure(400, "INVALID_ARGUMENT", "tenantId and reservationId must be positive");
    }
    try {
      String reason = (req.reason() == null || req.reason().isBlank())
          ? "AGREEMENT_LOCAL_COMMIT_FAILED" : req.reason();
      ReservationService.ReservationResult res = service.releaseReservation(
          req.tenantId(), req.reservationId(), reason, null);
      return ReservationCommitReply.success(res.reservationId(), res.reservationNo(), res.status());
    } catch (BusinessException ex) {
      return ReservationCommitReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (IllegalArgumentException ex) {
      return ReservationCommitReply.failure(400, "INVALID_ARGUMENT", ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return ReservationCommitReply.failure(503, "RESERVATION_UNAVAILABLE", "Reservation release unavailable");
    }
  }
}
