package cc.ivera.alop.iam.application.saga;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaContext;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepRecord;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStepStatus;
import cc.ivera.alop.framework.saga.SagaStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Durable Saga coordinator for {@code alop-iam} tenant provisioning
 * ({@code USER_CREATED} → {@code MEMBERSHIP_CREATED} → {@code ROLE_ASSIGNED} → {@code COMPLETED}).
 *
 * <p>Persists every step in {@code saga_instance}/{@code saga_step} via {@link DurableSagaExecutor},
 * supports crash resumption skipping settled steps, reverse-order compensation on rejection, and
 * fail-closed {@link cc.ivera.alop.framework.saga.SagaStatus#MANUAL_INTERVENTION} parking on
 * {@code UNKNOWN} outcomes.
 */
public final class IamTenantProvisioningSaga {

  public static final String SAGA_TYPE = "iam.tenant.provisioning";
  public static final String STEP_USER_CREATED = "USER_CREATED";
  public static final String STEP_MEMBERSHIP_CREATED = "MEMBERSHIP_CREATED";
  public static final String STEP_ROLE_ASSIGNED = "ROLE_ASSIGNED";
  public static final String STEP_COMPLETED = "COMPLETED";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  @FunctionalInterface
  public interface ProvisioningStepExecutor {
    SagaStepResult execute(TenantProvisioningSagaState.Step step, SagaContext context);
  }

  @FunctionalInterface
  public interface ProvisioningStepCompensator {
    void compensate(TenantProvisioningSagaState.Step step, SagaContext context);
  }

  public record IamProvisioningPayload(long tenantId, String requestId, long adminUserId) {}

  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public IamTenantProvisioningSaga(
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public SagaInstance execute(
      long tenantId,
      String requestId,
      long adminUserId,
      ProvisioningStepExecutor stepExecutor,
      ProvisioningStepCompensator compensator) {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (requestId == null || requestId.isBlank()) {
      throw new IllegalArgumentException("requestId is required");
    }
    Objects.requireNonNull(stepExecutor, "stepExecutor must not be null");
    SagaDefinition definition = buildDefinition(stepExecutor, compensator);
    IamProvisioningPayload payload = new IamProvisioningPayload(tenantId, requestId.trim(), adminUserId);
    return withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenantId, requestId.trim(), toJson(payload)));
  }

  public SagaInstance compensate(
      long tenantId, String requestId, ProvisioningStepCompensator compensator) {
    SagaDefinition definition = buildDefinition((step, ctx) -> SagaStepResult.completed(), compensator);
    return withConnection(conn ->
        sagaExecutor.compensate(conn, definition, tenantId, requestId.trim()));
  }

  /** Rehydrates a {@link TenantProvisioningSagaState} view from persisted {@code saga_step} rows. */
  public Optional<TenantProvisioningSagaState> loadState(long tenantId, String requestId) {
    return withConnection(conn -> {
      Optional<SagaInstance> found = sagaStore.findByKey(conn, tenantId, SAGA_TYPE, requestId.trim());
      if (found.isEmpty()) {
        return Optional.empty();
      }
      TenantProvisioningSagaState state = new TenantProvisioningSagaState(requestId.trim(), tenantId);
      List<SagaStepRecord> steps = sagaStore.findSteps(conn, tenantId, found.get().id());
      for (SagaStepRecord step : steps) {
        if (step.status() == SagaStepStatus.SUCCEEDED) {
          TenantProvisioningSagaState.Step target =
              TenantProvisioningSagaState.Step.valueOf(step.stepName());
          if (state.step().canTransitionTo(target)) {
            state.advanceTo(target);
          }
        } else if (step.status() == SagaStepStatus.FAILED
            && state.step().canTransitionTo(TenantProvisioningSagaState.Step.FAILED)) {
          state.fail(step.lastError());
        }
      }
      return Optional.of(state);
    });
  }

  public Optional<SagaInstance> findSaga(long tenantId, String requestId) {
    return withConnection(conn -> sagaStore.findByKey(conn, tenantId, SAGA_TYPE, requestId.trim()));
  }

  /** Builds a durable {@link SagaDefinition} for registration in {@code SagaRecoveryJob}. */
  public static SagaDefinition recoveryDefinition(
      ProvisioningStepExecutor stepExecutor, ProvisioningStepCompensator compensator) {
    return buildDefinition(
        stepExecutor != null
            ? stepExecutor
            : (step, ctx) -> SagaStepResult.unknown(
                "IAM tenant provisioning interrupted at step " + step + "; manual verification required"),
        compensator);
  }

  private static SagaDefinition buildDefinition(
      ProvisioningStepExecutor stepExecutor, ProvisioningStepCompensator compensator) {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_USER_CREATED,
            1,
            ctx -> stepExecutor.execute(TenantProvisioningSagaState.Step.USER_CREATED, ctx),
            compensator == null ? null
                : ctx -> compensator.compensate(TenantProvisioningSagaState.Step.USER_CREATED, ctx)),
        new SagaDefinition.Step(
            STEP_MEMBERSHIP_CREATED,
            2,
            ctx -> stepExecutor.execute(TenantProvisioningSagaState.Step.MEMBERSHIP_CREATED, ctx),
            compensator == null ? null
                : ctx -> compensator.compensate(TenantProvisioningSagaState.Step.MEMBERSHIP_CREATED, ctx)),
        new SagaDefinition.Step(
            STEP_ROLE_ASSIGNED,
            3,
            ctx -> stepExecutor.execute(TenantProvisioningSagaState.Step.ROLE_ASSIGNED, ctx),
            compensator == null ? null
                : ctx -> compensator.compensate(TenantProvisioningSagaState.Step.ROLE_ASSIGNED, ctx)),
        new SagaDefinition.Step(
            STEP_COMPLETED,
            4,
            ctx -> stepExecutor.execute(TenantProvisioningSagaState.Step.COMPLETED, ctx),
            null));
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T withConnection(ConnectionWork<T> work) {
    try (Connection connection = dataSource.getConnection()) {
      return work.run(connection);
    } catch (SQLException ex) {
      throw new IllegalStateException("Durable IAM provisioning saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize IAM provisioning payload", ex);
    }
  }
}
