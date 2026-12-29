package cc.ivera.alop.tenant.application.saga;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaContext;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.tenant.domain.retention.TenantRetentionCheck;
import cc.ivera.alop.tenant.domain.retention.TenantRetentionPolicy;
import cc.ivera.alop.tenant.domain.tenant.Tenant;
import cc.ivera.alop.tenant.domain.tenant.TenantStatus;
import cc.ivera.alop.tenant.domain.tenant.TenantTerminationReadiness;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import javax.sql.DataSource;

/**
 * Durable Saga coordinating termination closure checks combining in-flight settlement readiness
 * with data retention/export prerequisites before transitioning a tenant to {@code TERMINATED}.
 *
 * <p>Blocked prerequisites persist {@code RETRY_WAIT} for scheduled re-evaluation via
 * {@link cc.ivera.alop.framework.saga.SagaRecoveryJob}; indeterminate settlement status parks in
 * {@link cc.ivera.alop.framework.saga.SagaStatus#MANUAL_INTERVENTION} so a tenant is never
 * terminated blindly.
 */
public final class TenantRetentionSaga {

  public static final String SAGA_TYPE = "tenant.retention";
  public static final String STEP_EVALUATE_CLOSURE = "evaluate_closure_prerequisites";
  public static final String STEP_FINALIZE_TERMINATION = "finalize_termination";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public record ClosureEvaluation(boolean readyToFinalize, String blockingReason) {}

  public record RetentionPayload(
      long tenantId,
      String terminationRequestedAt,
      int retentionDays,
      boolean exportRequired,
      boolean legalHold,
      boolean exportCompleted) {}

  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public TenantRetentionSaga(
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public ClosureEvaluation evaluateClosure(
      TenantRetentionPolicy policy,
      Instant terminationRequestedAt,
      boolean exportCompleted,
      TenantTerminationReadiness settlementReadiness,
      Instant now) {
    Objects.requireNonNull(settlementReadiness, "settlementReadiness");
    if (!settlementReadiness.isReady()) {
      return new ClosureEvaluation(false, "IN_FLIGHT_SETTLEMENT_PENDING");
    }
    TenantRetentionCheck retentionCheck = TenantRetentionCheck.evaluate(
        policy, terminationRequestedAt, exportCompleted, now);
    if (!retentionCheck.allowed()) {
      return new ClosureEvaluation(false, retentionCheck.blockingReason());
    }
    return new ClosureEvaluation(true, null);
  }

  /**
   * Durably evaluates closure prerequisites and transitions {@code tenant} to {@code TERMINATED}
   * when ready. Blocked prerequisites persist {@code RETRY_WAIT} before enforcing the domain guard.
   */
  public SagaInstance finalizeIfReady(
      Tenant tenant,
      TenantRetentionPolicy policy,
      Instant terminationRequestedAt,
      boolean exportCompleted,
      TenantTerminationReadiness settlementReadiness,
      Instant now) {
    Objects.requireNonNull(tenant, "tenant");
    Objects.requireNonNull(policy, "policy");
    Objects.requireNonNull(terminationRequestedAt, "terminationRequestedAt");
    Objects.requireNonNull(settlementReadiness, "settlementReadiness");
    Objects.requireNonNull(now, "now");

    ClosureEvaluation evaluation = evaluateClosure(
        policy, terminationRequestedAt, exportCompleted, settlementReadiness, now);
    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_EVALUATE_CLOSURE,
            1,
            ctx -> evaluation.readyToFinalize()
                ? SagaStepResult.completed()
                : SagaStepResult.retryableFailure(evaluation.blockingReason()),
            null),
        new SagaDefinition.Step(
            STEP_FINALIZE_TERMINATION,
            2,
            ctx -> {
              if (tenant.status() != TenantStatus.TERMINATED) {
                tenant.finalizeTermination(TenantTerminationReadiness.ready());
              }
              return SagaStepResult.completed();
            },
            null));

    RetentionPayload payload = new RetentionPayload(
        tenant.id(),
        terminationRequestedAt.toString(),
        policy.retentionDays(),
        policy.exportRequired(),
        policy.legalHold(),
        exportCompleted);

    SagaInstance instance = withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenant.id(), retentionSagaKey(tenant.id()), toJson(payload)));
    if (!evaluation.readyToFinalize()) {
      tenant.finalizeTermination(TenantTerminationReadiness.blocked());
    }
    return instance;
  }

  /**
   * Drives retention closure using an external readiness/finalization callback, supporting
   * {@link SagaStepResult#unknown(String)} fail-closed parking and {@code SagaRecoveryJob} replay.
   */
  public SagaInstance advanceClosure(
      long tenantId,
      RetentionPayload payload,
      Function<SagaContext, SagaStepResult> evaluateStep,
      Function<SagaContext, SagaStepResult> finalizeStep) {
    Objects.requireNonNull(payload, "payload");
    Objects.requireNonNull(evaluateStep, "evaluateStep");
    Objects.requireNonNull(finalizeStep, "finalizeStep");
    SagaDefinition definition = recoveryDefinition(evaluateStep, finalizeStep);
    return withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenantId, retentionSagaKey(tenantId), toJson(payload)));
  }

  public Optional<SagaInstance> findSaga(long tenantId) {
    return withConnection(conn ->
        sagaStore.findByKey(conn, tenantId, SAGA_TYPE, retentionSagaKey(tenantId)));
  }

  /** Builds a durable {@link SagaDefinition} for registration in {@code SagaRecoveryJob}. */
  public SagaDefinition recoveryDefinition(
      Function<SagaContext, SagaStepResult> evaluateStep,
      Function<SagaContext, SagaStepResult> finalizeStep) {
    Function<SagaContext, SagaStepResult> evaluator = evaluateStep != null
        ? evaluateStep
        : ctx -> SagaStepResult.unknown("Retention readiness evaluator unavailable");
    Function<SagaContext, SagaStepResult> finalizer = finalizeStep != null
        ? finalizeStep
        : ctx -> SagaStepResult.completed();
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(STEP_EVALUATE_CLOSURE, 1, evaluator::apply, null),
        new SagaDefinition.Step(STEP_FINALIZE_TERMINATION, 2, finalizer::apply, null));
  }

  public static String retentionSagaKey(long tenantId) {
    return "retention:" + tenantId;
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T withConnection(ConnectionWork<T> work) {
    try (Connection connection = dataSource.getConnection()) {
      return work.run(connection);
    } catch (SQLException ex) {
      throw new IllegalStateException("Durable tenant retention saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize tenant retention payload", ex);
    }
  }
}
