package com.company.alop.agreement.application.saga;

/** Port to Reservation/Asset commit & idempotent release endpoints (ADR-006). */
public interface ReservationCommitPort {

  enum Result { COMMITTED, UNKNOWN, FAILED }

  Result commitReservation(long tenantId, long reservationId, long agreementId, String requestId);

  Result queryCommitStatus(long tenantId, long reservationId, String requestId);

  /** Idempotent ReleaseCommittedReservation; must never delete occupancy rows directly. */
  void releaseCommittedReservation(long tenantId, long reservationId, String requestId);
}
