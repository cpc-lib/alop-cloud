package cc.ivera.alop.reservation.api.rpc;

import java.io.Serializable;

/**
 * Dubbo 3 Triple internal RPC contract exposed by {@code alop-reservation} for Agreement Sign
 * Saga commit, status reconciliation, and compensating release.
 */
public interface ReservationCommitRpcService {

  ReservationCommitReply commitReservation(CommitReservationRequest request);

  ReservationCommitReply queryReservationStatus(long tenantId, long reservationId);

  ReservationCommitReply releaseReservation(ReleaseReservationRequest request);

  record CommitReservationRequest(
      long tenantId,
      long reservationId,
      long agreementId,
      String requestId,
      Integer expectedVersion) implements Serializable {}

  record ReleaseReservationRequest(
      long tenantId,
      long reservationId,
      String reason,
      String requestId) implements Serializable {}

  record ReservationCommitReply(
      boolean ok,
      long reservationId,
      String reservationNo,
      String status,
      int httpStatus,
      String errorCode,
      String errorMessage) implements Serializable {

    public static ReservationCommitReply success(long reservationId, String reservationNo, String status) {
      return new ReservationCommitReply(true, reservationId, reservationNo, status, 200, null, null);
    }

    public static ReservationCommitReply failure(int httpStatus, String code, String message) {
      return new ReservationCommitReply(false, 0L, null, null, httpStatus, code, message);
    }
  }
}
