package com.company.alop.reservation.api.client;

/** Cross-service internal command contract for reservation state transitions. */
public interface ReservationCommandClient {

  record CommandResult(long reservationId, String reservationNo, String status) {}

  CommandResult commit(
      long tenantId,
      long reservationId,
      long agreementId,
      String requestId,
      Integer expectedVersion);

  CommandResult expire(
      long tenantId,
      long reservationId,
      String requestId,
      Integer expectedVersion);

  CommandResult release(
      long tenantId,
      long reservationId,
      String reason,
      Integer expectedVersion);
}
