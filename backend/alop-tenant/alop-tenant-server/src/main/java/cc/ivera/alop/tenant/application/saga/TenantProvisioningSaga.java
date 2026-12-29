package cc.ivera.alop.tenant.application.saga;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaContext;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepRecord;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStepStatus;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.tenant.domain.model.TenantId;
import cc.ivera.alop.tenant.domain.provisioning.TenantProvisioningPlan;
import cc.ivera.alop.tenant.domain.provisioning.TenantProvisioningStep;
import cc.ivera.alop.tenant.domain.tenant.Tenant;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Durable Saga coordinating idempotent tenant baseline provisioning before activating the tenant.
 *
 * <p>Backed by {@link DurableSagaExecutor} over {@code saga_instance}/{@code saga_step}, so every
 * baseline step is persisted before advancing, crashes resume from the last settled step, reverse
 * compensations roll back settled steps on rejection, and {@code UNKNOWN} outcomes park in
 * {@link SagaStatus#MANUAL_INTERVENTION}.
 */
public final class TenantProvisioningSaga {

  public static final String SAGA_TYPE = "tenant.provisioning";
  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  @FunctionalInterface
  public interface StepExecutor {
    SagaStepResult execute(TenantProvisioningStep step, SagaContext context);
  }

  @FunctionalInterface
  public interface StepCompensator {
    void compensate(TenantProvisioningStep step, SagaContext context);
  }

  public record ProvisioningPayload(long tenantId, String requestId) {}

  private final TenantProvisioningPlan plan;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public TenantProvisioningSaga(
      TenantId tenantId,
      String requestId,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.plan = new TenantProvisioningPlan(tenantId, requestId);
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
    hydratePlanFromStore();
  }

  /** Marks and durably persists one prerequisite baseline step as {@code SUCCEEDED}. */
  public void completeBaselineStep(TenantProvisioningStep step) {
    Objects.requireNonNull(step, "step");
    if (step == TenantProvisioningStep.ACTIVATE_TENANT) {
      throw new IllegalArgumentException("Use completeActivation(Tenant) for final activation");
    }
    withConnection(conn -> {
      Instant now = Instant.now();
      SagaInstance instance = sagaStore.createIfAbsent(
          conn, plan.tenantId().value(), SAGA_TYPE, plan.requestId(),
          toJson(new ProvisioningPayload(plan.tenantId().value(), plan.requestId())), now);
      sagaStore.saveStep(conn, new SagaStepRecord(
          instance.id(), plan.tenantId().value(), step.name(), stepSeq(step),
          SagaStepStatus.SUCCEEDED, 1, null, now));
      return null;
    });
    plan.markCompleted(step);
  }

  /** Records a step failure and parks the durable saga in {@link SagaStatus#MANUAL_INTERVENTION}. */
  public void recordFailure(TenantProvisioningStep step, String errorCode) {
    Objects.requireNonNull(step, "step");
    plan.markFailed(step, errorCode);
    withConnection(conn -> {
      Instant now = Instant.now();
      SagaInstance instance = sagaStore.createIfAbsent(
          conn, plan.tenantId().value(), SAGA_TYPE, plan.requestId(),
          toJson(new ProvisioningPayload(plan.tenantId().value(), plan.requestId())), now);
      sagaStore.saveStep(conn, new SagaStepRecord(
          instance.id(), plan.tenantId().value(), step.name(), stepSeq(step),
          SagaStepStatus.FAILED, 1, errorCode, now));
      sagaStore.transition(conn, plan.tenantId().value(), instance.id(),
          instance.status(), SagaStatus.MANUAL_INTERVENTION, instance.attemptCount() + 1,
          errorCode, null, now);
      return null;
    });
  }

  /**
   * Verifies all baseline steps are settled (including steps persisted before a crash) and drives
   * final activation through {@link DurableSagaExecutor}.
   */
  public void completeActivation(Tenant tenant) {
    Objects.requireNonNull(tenant, "tenant");
    if (tenant.id() != plan.tenantId().value()) {
      throw new IllegalArgumentException("Tenant does not match provisioning saga");
    }
    hydratePlanFromStore();
    for (TenantProvisioningStep step : TenantProvisioningStep.values()) {
      if (step != TenantProvisioningStep.ACTIVATE_TENANT
          && plan.stateOf(step) != TenantProvisioningPlan.StepState.COMPLETED) {
        throw new IllegalStateException("Prerequisite step not completed: " + step);
      }
    }
    SagaDefinition definition = buildDefinition(
        (step, ctx) -> {
          if (step == TenantProvisioningStep.ACTIVATE_TENANT) {
            tenant.provisionSucceeded();
          }
          return SagaStepResult.completed();
        },
        null);
    SagaInstance instance = withConnection(conn -> sagaExecutor.advance(
        conn, definition, plan.tenantId().value(), plan.requestId(),
        toJson(new ProvisioningPayload(plan.tenantId().value(), plan.requestId()))));
    if (instance.status() != SagaStatus.COMPLETED) {
      throw new IllegalStateException(
          "Tenant provisioning activation did not complete: status=" + instance.status());
    }
    plan.markCompleted(TenantProvisioningStep.ACTIVATE_TENANT);
  }

  /**
   * Drives all 5 ordered provisioning steps through {@link DurableSagaExecutor} with pluggable
   * step actions and reverse-order compensations.
   */
  public SagaInstance execute(StepExecutor stepExecutor, StepCompensator compensator) {
    Objects.requireNonNull(stepExecutor, "stepExecutor must not be null");
    SagaDefinition definition = buildDefinition(stepExecutor, compensator);
    SagaInstance instance = withConnection(conn -> sagaExecutor.advance(
        conn, definition, plan.tenantId().value(), plan.requestId(),
        toJson(new ProvisioningPayload(plan.tenantId().value(), plan.requestId()))));
    hydratePlanFromStore();
    return instance;
  }

  /** Compensates settled provisioning steps in reverse order via {@link DurableSagaExecutor}. */
  public SagaInstance compensate(StepCompensator compensator) {
    SagaDefinition definition = buildDefinition((step, ctx) -> SagaStepResult.completed(), compensator);
    return withConnection(conn -> sagaExecutor.compensate(
        conn, definition, plan.tenantId().value(), plan.requestId()));
  }

  public Optional<SagaInstance> findSaga() {
    return withConnection(conn ->
        sagaStore.findByKey(conn, plan.tenantId().value(), SAGA_TYPE, plan.requestId()));
  }

  public TenantProvisioningPlan plan() {
    return plan;
  }

  /** Builds a durable {@link SagaDefinition} for registration in {@code SagaRecoveryJob}. */
  public static SagaDefinition recoveryDefinition(
      StepExecutor stepExecutor, StepCompensator compensator) {
    return buildDefinition(
        stepExecutor != null ? stepExecutor : (step, ctx) -> SagaStepResult.completed(),
        compensator);
  }

  private static SagaDefinition buildDefinition(
      StepExecutor stepExecutor, StepCompensator compensator) {
    TenantProvisioningStep[] values = TenantProvisioningStep.values();
    SagaDefinition.Step[] steps = new SagaDefinition.Step[values.length];
    for (int i = 0; i < values.length; i++) {
      TenantProvisioningStep step = values[i];
      steps[i] = new SagaDefinition.Step(
          step.name(),
          i + 1,
          ctx -> stepExecutor.execute(step, ctx),
          compensator == null ? null : ctx -> compensator.compensate(step, ctx));
    }
    return SagaDefinition.of(SAGA_TYPE, steps);
  }

  private static int stepSeq(TenantProvisioningStep step) {
    return step.ordinal() + 1;
  }

  private void hydratePlanFromStore() {
    withConnection(conn -> {
      Optional<SagaInstance> found =
          sagaStore.findByKey(conn, plan.tenantId().value(), SAGA_TYPE, plan.requestId());
      if (found.isEmpty()) {
        return null;
      }
      List<SagaStepRecord> persistedSteps =
          sagaStore.findSteps(conn, plan.tenantId().value(), found.get().id());
      for (SagaStepRecord record : persistedSteps) {
        TenantProvisioningStep step;
        try {
          step = TenantProvisioningStep.valueOf(record.stepName());
        } catch (IllegalArgumentException ignored) {
          continue;
        }
        if (record.status() == SagaStepStatus.SUCCEEDED) {
          plan.markCompleted(step);
        } else if (record.status() == SagaStepStatus.FAILED
            && plan.stateOf(step) != TenantProvisioningPlan.StepState.COMPLETED) {
          plan.markFailed(step, record.lastError());
        }
      }
      return null;
    });
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T withConnection(ConnectionWork<T> work) {
    try (Connection connection = dataSource.getConnection()) {
      return work.run(connection);
    } catch (SQLException ex) {
      throw new IllegalStateException("Durable tenant provisioning saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize tenant provisioning payload", ex);
    }
  }
}
