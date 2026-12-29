package cc.ivera.alop.billing.application.saga;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaCompensationHandler;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepHandler;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Durable coordinator for Billing cross-domain handoffs (e.g. {@code BillIssued} → Finance
 * {@code Receivable}) backed by {@link DurableSagaExecutor} over {@code saga_instance}/{@code saga_step}.
 *
 * <p>Never blindly retries {@link BillingSagaStep.Status#UNKNOWN} steps: {@code UNKNOWN} outcomes
 * park in {@link cc.ivera.alop.framework.saga.SagaStatus#MANUAL_INTERVENTION} with alerting.
 */
public final class BillingSagaCoordinator {

  public static final String SAGA_TYPE = "billing.handoff";
  public static final String STEP_CREATE_RECEIVABLE = "create_receivable";
  public static final String STEP_EMIT_OUTBOX = "emit_billing_handoff_event";

  private final int maxAttempts;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public BillingSagaCoordinator(
      int maxAttempts,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    if (maxAttempts <= 0) {
      throw new IllegalArgumentException("maxAttempts must be positive");
    }
    this.maxAttempts = maxAttempts;
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  /**
   * Drives a durable multi-step billing handoff saga ({@code create_receivable} →
   * {@code emit_billing_handoff_event}) through {@link DurableSagaExecutor}.
   */
  public SagaInstance executeHandoff(
      long tenantId,
      String idempotencyKey,
      String payloadJson,
      SagaStepHandler createReceivableAction,
      SagaCompensationHandler compensateReceivable,
      SagaStepHandler emitEventAction) {
    Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
    Objects.requireNonNull(createReceivableAction, "createReceivableAction must not be null");
    Objects.requireNonNull(emitEventAction, "emitEventAction must not be null");
    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_CREATE_RECEIVABLE, 1, createReceivableAction, compensateReceivable),
        new SagaDefinition.Step(STEP_EMIT_OUTBOX, 2, emitEventAction, null));
    return withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenantId, idempotencyKey, payloadJson));
  }

  public SagaInstance compensateHandoff(
      long tenantId,
      String idempotencyKey,
      SagaCompensationHandler compensateReceivable) {
    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_CREATE_RECEIVABLE, 1, ctx -> SagaStepResult.completed(), compensateReceivable),
        new SagaDefinition.Step(STEP_EMIT_OUTBOX, 2, ctx -> SagaStepResult.completed(), null));
    return withConnection(conn ->
        sagaExecutor.compensate(conn, definition, tenantId, idempotencyKey));
  }

  public Optional<SagaInstance> findSaga(long tenantId, String idempotencyKey) {
    return withConnection(conn -> sagaStore.findByKey(conn, tenantId, SAGA_TYPE, idempotencyKey));
  }

  /** Returns the durable {@link SagaDefinition} for registration in {@code SagaRecoveryJob}. */
  public SagaDefinition recoveryDefinition(
      SagaStepHandler createReceivableAction,
      SagaCompensationHandler compensateReceivable,
      SagaStepHandler emitEventAction) {
    SagaStepHandler step1 = createReceivableAction != null
        ? createReceivableAction
        : ctx -> SagaStepResult.unknown("Billing receivable handoff requires manual verification");
    SagaStepHandler step2 = emitEventAction != null
        ? emitEventAction
        : ctx -> SagaStepResult.completed();
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(STEP_CREATE_RECEIVABLE, 1, step1, compensateReceivable),
        new SagaDefinition.Step(STEP_EMIT_OUTBOX, 2, step2, null));
  }

  public BillingSagaStep markRunning(BillingSagaStep step, Instant now) {
    Objects.requireNonNull(step, "step must not be null");
    Objects.requireNonNull(now, "now must not be null");
    if (!step.canSafelyRetry()) {
      throw new IllegalStateException(
          "Saga step " + step.stepName() + " in status " + step.status() + " cannot be retried blindly");
    }
    return new BillingSagaStep(
        step.stepName(),
        step.idempotencyKey(),
        BillingSagaStep.Status.RUNNING,
        step.attemptCount() + 1,
        null,
        now);
  }

  public BillingSagaStep markSucceeded(BillingSagaStep step, Instant now) {
    Objects.requireNonNull(step, "step must not be null");
    Objects.requireNonNull(now, "now must not be null");
    return new BillingSagaStep(
        step.stepName(),
        step.idempotencyKey(),
        BillingSagaStep.Status.SUCCEEDED,
        step.attemptCount(),
        null,
        now);
  }

  public BillingSagaStep markUnknown(BillingSagaStep step, String error, Instant now) {
    Objects.requireNonNull(step, "step must not be null");
    Objects.requireNonNull(now, "now must not be null");
    return new BillingSagaStep(
        step.stepName(),
        step.idempotencyKey(),
        BillingSagaStep.Status.UNKNOWN,
        step.attemptCount(),
        error,
        now);
  }

  public BillingSagaStep markRetryableFailure(BillingSagaStep step, String error, Instant now) {
    Objects.requireNonNull(step, "step must not be null");
    Objects.requireNonNull(now, "now must not be null");
    BillingSagaStep.Status next = step.attemptCount() >= maxAttempts
        ? BillingSagaStep.Status.FAILED_TERMINAL
        : BillingSagaStep.Status.RETRY_WAIT;
    return new BillingSagaStep(
        step.stepName(),
        step.idempotencyKey(),
        next,
        step.attemptCount(),
        error,
        now);
  }

  public int maxAttempts() {
    return maxAttempts;
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T withConnection(ConnectionWork<T> work) {
    try (Connection connection = dataSource.getConnection()) {
      return work.run(connection);
    } catch (SQLException ex) {
      throw new IllegalStateException("Durable billing saga error: " + ex.getMessage(), ex);
    }
  }
}
