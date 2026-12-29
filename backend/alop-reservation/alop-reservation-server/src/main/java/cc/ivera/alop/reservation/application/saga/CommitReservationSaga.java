package cc.ivera.alop.reservation.application.saga;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.reservation.application.command.ReservationCommands;
import cc.ivera.alop.reservation.application.service.ReservationService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javax.sql.DataSource;

/**
 * Durable Saga coordinating {@code CommitReservation(reservationId, agreementId)} with
 * authoritative pre-commit conflict verification and idempotent compensation release.
 */
public final class CommitReservationSaga {

  public static final String SAGA_TYPE = "reservation.commit";
  public static final String STEP_VERIFY_CONFLICT = "verify_authoritative_conflict";
  public static final String STEP_COMMIT_RESERVATION = "commit_reservation";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public enum ConflictCheckOutcome {
    CLEAR,
    CONFLICT,
    UNKNOWN
  }

  public enum Outcome {
    COMMITTED,
    CONFLICT_REJECTED,
    RELEASED_COMPENSATED,
    MANUAL_INTERVENTION
  }

  public record SagaResult(
      Outcome outcome,
      long reservationId,
      long agreementId,
      String status,
      String reason) {}

  public record CommitSagaPayload(
      long tenantId,
      long reservationId,
      long agreementId,
      String sagaRequestId,
      Integer expectedVersion,
      String compensationId) {

    CommitSagaPayload withCompensationId(String newCompensationId) {
      return new CommitSagaPayload(
          tenantId, reservationId, agreementId, sagaRequestId, expectedVersion, newCompensationId);
    }
  }

  private final ReservationService reservationService;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public CommitReservationSaga(
      ReservationService reservationService,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.reservationService = Objects.requireNonNull(
        reservationService, "reservationService must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public SagaResult execute(
      ReservationCommands.CommitReservationCommand command,
      Integer expectedVersion,
      BooleanSupplier authoritativeConflictClear) throws SQLException {
    Objects.requireNonNull(authoritativeConflictClear, "authoritativeConflictClear must not be null");
    return executeWithProbe(
        command,
        expectedVersion,
        () -> authoritativeConflictClear.getAsBoolean()
            ? ConflictCheckOutcome.CLEAR
            : ConflictCheckOutcome.CONFLICT);
  }

  public SagaResult executeWithProbe(
      ReservationCommands.CommitReservationCommand command,
      Integer expectedVersion,
      Supplier<ConflictCheckOutcome> conflictProbe) throws SQLException {
    Objects.requireNonNull(command, "command must not be null");
    Objects.requireNonNull(conflictProbe, "conflictProbe must not be null");

    AtomicReference<ReservationService.ReservationResult> committedRef = new AtomicReference<>();
    AtomicReference<SQLException> sqlFailure = new AtomicReference<>();
    AtomicReference<BusinessException> businessFailure = new AtomicReference<>();

    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_VERIFY_CONFLICT,
            1,
            ctx -> {
              ConflictCheckOutcome outcome = conflictProbe.get();
              if (outcome == null || outcome == ConflictCheckOutcome.UNKNOWN) {
                return SagaStepResult.unknown("Authoritative asset conflict check returned UNKNOWN");
              }
              if (outcome == ConflictCheckOutcome.CONFLICT) {
                return SagaStepResult.retryableFailure(
                    "Authoritative asset conflict check rejected commit");
              }
              return SagaStepResult.completed();
            },
            null),
        new SagaDefinition.Step(
            STEP_COMMIT_RESERVATION,
            2,
            ctx -> {
              try {
                ReservationService.ReservationResult committed = reservationService.commitReservation(
                    command.tenantId(),
                    command.reservationId(),
                    command.agreementId(),
                    command.sagaRequestId(),
                    expectedVersion);
                committedRef.set(committed);
                return SagaStepResult.completed();
              } catch (SQLException ex) {
                sqlFailure.set(ex);
                return SagaStepResult.retryableFailure(ex.getMessage());
              } catch (BusinessException ex) {
                businessFailure.set(ex);
                return SagaStepResult.compensate(ex.error().code());
              }
            },
            ctx -> releaseQuietly(
                command.tenantId(), command.reservationId(),
                "comp:" + command.sagaRequestId(), null)));

    CommitSagaPayload payload = new CommitSagaPayload(
        command.tenantId(),
        command.reservationId(),
        command.agreementId(),
        command.sagaRequestId(),
        expectedVersion,
        null);

    SagaInstance instance;
    try (Connection conn = dataSource.getConnection()) {
      instance = sagaExecutor.advance(
          conn, definition, command.tenantId(), command.sagaRequestId(), toJson(payload));
    }

    if (sqlFailure.get() != null) {
      throw sqlFailure.get();
    }
    if (businessFailure.get() != null) {
      throw businessFailure.get();
    }
    if (instance.status() == SagaStatus.COMPLETED) {
      ReservationService.ReservationResult res = committedRef.get();
      String status = res != null ? res.status() : "COMMITTED";
      return new SagaResult(
          Outcome.COMMITTED, command.reservationId(), command.agreementId(), status, null);
    }
    if (instance.status() == SagaStatus.MANUAL_INTERVENTION) {
      return new SagaResult(
          Outcome.MANUAL_INTERVENTION, command.reservationId(), command.agreementId(),
          "MANUAL_INTERVENTION", instance.lastError());
    }
    return new SagaResult(
        Outcome.CONFLICT_REJECTED,
        command.reservationId(),
        command.agreementId(),
        "CONFLICT",
        instance.lastError());
  }

  public SagaResult compensate(
      ReservationCommands.ReleaseCommittedReservationCommand command,
      long agreementId,
      Integer expectedVersion) throws SQLException {
    return compensate(command, command.compensationId(), agreementId, expectedVersion);
  }

  public SagaResult compensate(
      ReservationCommands.ReleaseCommittedReservationCommand command,
      String sagaKey,
      long agreementId,
      Integer expectedVersion) throws SQLException {
    Objects.requireNonNull(command, "command must not be null");
    AtomicReference<ReservationService.ReservationResult> releasedRef = new AtomicReference<>();
    AtomicReference<BusinessException> businessFailure = new AtomicReference<>();
    AtomicReference<SQLException> sqlFailure = new AtomicReference<>();

    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(STEP_VERIFY_CONFLICT, 1, ctx -> SagaStepResult.completed(), null),
        new SagaDefinition.Step(
            STEP_COMMIT_RESERVATION,
            2,
            ctx -> SagaStepResult.completed(),
            ctx -> {
              try {
                ReservationService.ReservationResult released = reservationService.releaseReservation(
                    command.tenantId(),
                    command.reservationId(),
                    command.compensationId(),
                    expectedVersion);
                releasedRef.set(released);
              } catch (BusinessException ex) {
                businessFailure.set(ex);
                throw ex;
              } catch (SQLException ex) {
                sqlFailure.set(ex);
                throw new IllegalStateException("Release reservation SQL failure", ex);
              }
            }));

    try (Connection conn = dataSource.getConnection()) {
      Optional<SagaInstance> existing =
          sagaStore.findByKey(conn, command.tenantId(), SAGA_TYPE, sagaKey);
      if (existing.isPresent()) {
        sagaExecutor.compensate(conn, definition, command.tenantId(), sagaKey);
      } else {
        try {
          ReservationService.ReservationResult released = reservationService.releaseReservation(
              command.tenantId(), command.reservationId(), command.compensationId(), expectedVersion);
          releasedRef.set(released);
        } catch (BusinessException ex) {
          businessFailure.set(ex);
        }
      }
    }

    if (sqlFailure.get() != null) {
      throw sqlFailure.get();
    }
    if (businessFailure.get() != null) {
      return new SagaResult(
          Outcome.CONFLICT_REJECTED,
          command.reservationId(),
          agreementId,
          "COMPENSATION_CONFLICT",
          businessFailure.get().error().code());
    }
    ReservationService.ReservationResult released = releasedRef.get();
    return new SagaResult(
        Outcome.RELEASED_COMPENSATED,
        released != null ? released.reservationId() : command.reservationId(),
        agreementId,
        released != null ? released.status() : "RELEASED",
        "Compensated via release");
  }

  public Optional<SagaInstance> findSaga(long tenantId, String sagaRequestId) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      return sagaStore.findByKey(conn, tenantId, SAGA_TYPE, sagaRequestId);
    }
  }

  /** Returns the durable {@link SagaDefinition} for registration in {@code SagaRecoveryJob}. */
  public SagaDefinition recoveryDefinition(Supplier<ConflictCheckOutcome> conflictProbe) {
    Supplier<ConflictCheckOutcome> probe = conflictProbe != null
        ? conflictProbe
        : () -> ConflictCheckOutcome.UNKNOWN;
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_VERIFY_CONFLICT,
            1,
            ctx -> {
              ConflictCheckOutcome outcome = probe.get();
              if (outcome == null || outcome == ConflictCheckOutcome.UNKNOWN) {
                return SagaStepResult.unknown("Conflict verification outcome UNKNOWN");
              }
              return outcome == ConflictCheckOutcome.CLEAR
                  ? SagaStepResult.completed()
                  : SagaStepResult.retryableFailure("CONFLICT_REJECTED");
            },
            null),
        new SagaDefinition.Step(
            STEP_COMMIT_RESERVATION,
            2,
            ctx -> {
              CommitSagaPayload p = fromJson(ctx.payloadJson(), CommitSagaPayload.class);
              try {
                reservationService.commitReservation(
                    p.tenantId(), p.reservationId(), p.agreementId(), p.sagaRequestId(), null);
                return SagaStepResult.completed();
              } catch (BusinessException ex) {
                return SagaStepResult.compensate(ex.error().code());
              } catch (SQLException ex) {
                return SagaStepResult.retryableFailure(ex.getMessage());
              }
            },
            ctx -> {
              CommitSagaPayload p = fromJson(ctx.payloadJson(), CommitSagaPayload.class);
              String compId = p.compensationId() != null ? p.compensationId() : "comp:" + p.sagaRequestId();
              releaseQuietly(p.tenantId(), p.reservationId(), compId, null);
            }));
  }

  private void releaseQuietly(
      long tenantId, long reservationId, String compensationId, Integer expectedVersion) {
    try {
      reservationService.releaseReservation(tenantId, reservationId, compensationId, expectedVersion);
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to release reservation during compensation", ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize reservation commit saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize reservation commit saga payload", ex);
    }
  }
}
