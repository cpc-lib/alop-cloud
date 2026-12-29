package cc.ivera.alop.finance.application.saga;

import cc.ivera.alop.finance.api.enums.RefundReservationStatus;
import cc.ivera.alop.finance.domain.refundreservation.RefundAmountReservation;
import cc.ivera.alop.finance.domain.repository.RefundReservationRepository;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Durable Saga coordinator reconciling Finance {@link RefundAmountReservation} records with
 * authoritative Payment refund outcomes (ADR-013, Finance DOMAIN-SPEC section 17).
 *
 * <p>Every step is persisted via {@link DurableSagaExecutor} over {@code saga_instance}/{@code saga_step}.
 * {@link PaymentRefundPort.Outcome#UNKNOWN} immediately parks the saga in
 * {@link cc.ivera.alop.framework.saga.SagaStatus#MANUAL_INTERVENTION}, keeping the reservation
 * strictly {@code RESERVED} with zero blind retries.
 */
public class RefundReservationSagaCoordinator {

  public static final String SAGA_TYPE = "finance.refund.reconcile";
  public static final String STEP_QUERY_PAYMENT = "query_payment_refund";
  public static final String STEP_APPLY_RESERVATION = "apply_reservation_outcome";

  private static final String OUTCOME_NOT_FOUND = "NOT_FOUND";
  private static final String OUTCOME_ALREADY_SETTLED = "ALREADY_SETTLED";
  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  private final RefundReservationRepository reservations;
  private final PaymentRefundPort paymentRefundPort;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;
  private final SagaDefinition definition;

  public RefundReservationSagaCoordinator(
      RefundReservationRepository reservations,
      PaymentRefundPort paymentRefundPort,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.reservations = Objects.requireNonNull(reservations, "reservations must not be null");
    this.paymentRefundPort =
        Objects.requireNonNull(paymentRefundPort, "paymentRefundPort must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
    this.definition = buildDefinition();
  }

  public record ReconcilePayload(
      long tenantId,
      String refundRequestId,
      String reservationNo,
      String resolvedOutcome) {

    ReconcilePayload withOutcome(String newReservationNo, String newOutcome) {
      return new ReconcilePayload(tenantId, refundRequestId, newReservationNo, newOutcome);
    }
  }

  /**
   * Advances durable reconciliation for the given refund reservation request.
   *
   * <p>Returns {@link Optional#empty()} when no reservation exists for {@code refundRequestId}.
   */
  public Optional<RefundAmountReservation> advance(long tenantId, String refundRequestId) {
    if (refundRequestId == null || refundRequestId.isBlank()) {
      throw new IllegalArgumentException("refundRequestId must not be blank");
    }
    Optional<RefundAmountReservation> found = reservations.findByRequestId(tenantId, refundRequestId);
    if (found.isEmpty()) {
      return Optional.empty();
    }
    RefundAmountReservation reservation = found.get();
    if (reservation.status != RefundReservationStatus.RESERVED) {
      return Optional.of(reservation);
    }
    ReconcilePayload initialPayload =
        new ReconcilePayload(tenantId, refundRequestId, reservation.reservationNo, null);
    withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenantId, refundRequestId, toJson(initialPayload)));
    return reservations.findByRequestId(tenantId, refundRequestId);
  }

  /** Compensates a non-confirmed refund reconciliation saga in reverse step order. */
  public SagaInstance compensate(long tenantId, String refundRequestId) {
    return withConnection(conn -> sagaExecutor.compensate(conn, definition, tenantId, refundRequestId));
  }

  public Optional<SagaInstance> findSaga(long tenantId, String refundRequestId) {
    return withConnection(conn -> sagaStore.findByKey(conn, tenantId, SAGA_TYPE, refundRequestId));
  }

  /** Returns the durable {@link SagaDefinition} for registration in {@code SagaRecoveryJob}. */
  public SagaDefinition sagaDefinition() {
    return definition;
  }

  private SagaDefinition buildDefinition() {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_QUERY_PAYMENT,
            1,
            ctx -> {
              ReconcilePayload payload = fromJson(ctx.payloadJson(), ReconcilePayload.class);
              Optional<RefundAmountReservation> found =
                  reservations.findByRequestId(payload.tenantId(), payload.refundRequestId());
              if (found.isEmpty()) {
                return SagaStepResult.completedWithPayload(
                    toJson(payload.withOutcome(payload.reservationNo(), OUTCOME_NOT_FOUND)));
              }
              RefundAmountReservation reservation = found.get();
              if (reservation.status != RefundReservationStatus.RESERVED) {
                return SagaStepResult.completedWithPayload(
                    toJson(payload.withOutcome(reservation.reservationNo, OUTCOME_ALREADY_SETTLED)));
              }
              PaymentRefundPort.Outcome outcome =
                  paymentRefundPort.queryRefund(payload.tenantId(), payload.refundRequestId());
              if (outcome == null || outcome == PaymentRefundPort.Outcome.UNKNOWN) {
                reservation.keepReservedOnUnknown();
                return SagaStepResult.unknown(
                    "Payment refund outcome UNKNOWN for refundRequestId=" + payload.refundRequestId()
                        + "; keeping reservation " + reservation.reservationNo + " RESERVED");
              }
              return SagaStepResult.completedWithPayload(
                  toJson(payload.withOutcome(reservation.reservationNo, outcome.name())));
            },
            ctx -> {
              ReconcilePayload payload = fromJson(ctx.payloadJson(), ReconcilePayload.class);
              Optional<RefundAmountReservation> found =
                  reservations.findByRequestId(payload.tenantId(), payload.refundRequestId());
              if (found.isEmpty()) {
                return;
              }
              RefundAmountReservation reservation = found.get();
              if (reservation.status == RefundReservationStatus.RELEASED) {
                return;
              }
              if (reservation.status == RefundReservationStatus.CONFIRMED) {
                throw new IllegalStateException(
                    "Cannot auto-compensate CONFIRMED refund reservation " + reservation.reservationNo);
              }
              if (reservation.status == RefundReservationStatus.RESERVED) {
                reservation.release();
                reservations.save(reservation);
              }
            }),
        new SagaDefinition.Step(
            STEP_APPLY_RESERVATION,
            2,
            ctx -> {
              ReconcilePayload payload = fromJson(ctx.payloadJson(), ReconcilePayload.class);
              if (OUTCOME_NOT_FOUND.equals(payload.resolvedOutcome())
                  || OUTCOME_ALREADY_SETTLED.equals(payload.resolvedOutcome())) {
                return SagaStepResult.completed();
              }
              Optional<RefundAmountReservation> found =
                  reservations.findByRequestId(payload.tenantId(), payload.refundRequestId());
              if (found.isEmpty()) {
                return SagaStepResult.completed();
              }
              RefundAmountReservation reservation = found.get();
              if (PaymentRefundPort.Outcome.CONFIRMED.name().equals(payload.resolvedOutcome())) {
                if (reservation.status == RefundReservationStatus.CONFIRMED) {
                  return SagaStepResult.completed();
                }
                reservation.confirm(reservation.reservedAmount);
                reservations.save(reservation);
                return SagaStepResult.completed();
              }
              if (PaymentRefundPort.Outcome.FAILED.name().equals(payload.resolvedOutcome())) {
                if (reservation.status == RefundReservationStatus.RELEASED) {
                  return SagaStepResult.completed();
                }
                reservation.release();
                reservations.save(reservation);
                return SagaStepResult.completed();
              }
              return SagaStepResult.unknown(
                  "Unrecognized payment refund outcome: " + payload.resolvedOutcome());
            },
            ctx -> {
              ReconcilePayload payload = fromJson(ctx.payloadJson(), ReconcilePayload.class);
              if (PaymentRefundPort.Outcome.CONFIRMED.name().equals(payload.resolvedOutcome())) {
                throw new IllegalStateException(
                    "Confirmed refund reservation " + payload.reservationNo()
                        + " requires manual ledger reversal");
              }
            }));
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T withConnection(ConnectionWork<T> work) {
    try (Connection connection = dataSource.getConnection()) {
      return work.run(connection);
    } catch (SQLException ex) {
      throw new IllegalStateException("Durable finance saga persistence error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize finance saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize finance saga payload", ex);
    }
  }
}
