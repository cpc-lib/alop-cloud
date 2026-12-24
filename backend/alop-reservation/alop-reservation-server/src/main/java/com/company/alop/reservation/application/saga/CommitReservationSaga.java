package com.company.alop.reservation.application.saga;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.reservation.application.command.ReservationCommands;
import com.company.alop.reservation.application.service.ReservationService;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Coordinates the idempotent {@code CommitReservation(reservationId, agreementId)} saga.
 * Supports authoritative pre-commit conflict verification and compensation release on failure.
 */
public final class CommitReservationSaga {

  public enum Outcome {
    COMMITTED,
    CONFLICT_REJECTED,
    RELEASED_COMPENSATED
  }

  public record SagaResult(
      Outcome outcome,
      long reservationId,
      long agreementId,
      String status,
      String reason) {
  }

  private final ReservationService reservationService;

  public CommitReservationSaga(ReservationService reservationService) {
    this.reservationService = Objects.requireNonNull(
        reservationService, "reservationService must not be null");
  }

  public SagaResult execute(
      ReservationCommands.CommitReservationCommand command,
      Integer expectedVersion,
      BooleanSupplier authoritativeConflictClear) throws SQLException {
    Objects.requireNonNull(command, "command must not be null");
    Objects.requireNonNull(authoritativeConflictClear, "authoritativeConflictClear must not be null");

    if (!authoritativeConflictClear.getAsBoolean()) {
      return new SagaResult(
          Outcome.CONFLICT_REJECTED,
          command.reservationId(),
          command.agreementId(),
          "CONFLICT",
          "Authoritative asset conflict check rejected commit");
    }

    ReservationService.ReservationResult committed = reservationService.commitReservation(
        command.tenantId(),
        command.reservationId(),
        command.agreementId(),
        command.sagaRequestId(),
        expectedVersion);
    return new SagaResult(
        Outcome.COMMITTED,
        committed.reservationId(),
        command.agreementId(),
        committed.status(),
        null);
  }

  public SagaResult compensate(
      ReservationCommands.ReleaseCommittedReservationCommand command,
      long agreementId,
      Integer expectedVersion) throws SQLException {
    Objects.requireNonNull(command, "command must not be null");
    try {
      ReservationService.ReservationResult released = reservationService.releaseReservation(
          command.tenantId(),
          command.reservationId(),
          command.compensationId(),
          expectedVersion);
      return new SagaResult(
          Outcome.RELEASED_COMPENSATED,
          released.reservationId(),
          agreementId,
          released.status(),
          "Compensated via release");
    } catch (BusinessException ex) {
      return new SagaResult(
          Outcome.CONFLICT_REJECTED,
          command.reservationId(),
          agreementId,
          "COMPENSATION_CONFLICT",
          ex.error().code());
    }
  }
}
