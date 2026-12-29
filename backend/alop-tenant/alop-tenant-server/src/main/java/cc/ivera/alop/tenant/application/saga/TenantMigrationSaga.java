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
import cc.ivera.alop.tenant.api.enums.TenantRouteStatus;
import cc.ivera.alop.tenant.api.enums.TenantRouteType;
import cc.ivera.alop.tenant.domain.event.TenantRouteChangedEvent;
import cc.ivera.alop.tenant.domain.migration.TenantMigrationStatus;
import cc.ivera.alop.tenant.domain.migration.TenantMigrationTask;
import cc.ivera.alop.tenant.domain.route.TenantRoute;
import cc.ivera.alop.tenant.domain.service.TenantRouteChangeService;
import cc.ivera.alop.tenant.domain.tenant.Tenant;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

/**
 * Durable Saga coordinating zero-downtime tenant route migration with fail-closed reverse rollback.
 *
 * <p>Persists each stage ({@code drain_route} → {@code copy_and_verify} → {@code switch_and_complete})
 * through {@link DurableSagaExecutor}. Abort/rollback executes reverse-order compensation restoring
 * the active source route, while {@code UNKNOWN} cutover outcomes park in
 * {@link SagaStatus#MANUAL_INTERVENTION} with zero blind retry.
 */
public final class TenantMigrationSaga {

  public static final String SAGA_TYPE = "tenant.migration";
  public static final String STEP_DRAIN_ROUTE = "drain_route";
  public static final String STEP_COPY_AND_VERIFY = "copy_and_verify";
  public static final String STEP_SWITCH_AND_COMPLETE = "switch_and_complete";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  @FunctionalInterface
  public interface MigrationStepHook {
    SagaStepResult run(String stepName, SagaContext context);
  }

  public record MigrationPayload(
      long tenantId,
      long taskId,
      String sourceDatasourceKey,
      String targetDatasourceKey,
      String errorCode) {}

  private final TenantRouteChangeService routeChangeService;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public TenantMigrationSaga(
      TenantRouteChangeService routeChangeService,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.routeChangeService = Objects.requireNonNull(routeChangeService, "routeChangeService");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public void startDrain(TenantRoute route, TenantMigrationTask task, Instant now) {
    Objects.requireNonNull(route, "route");
    Objects.requireNonNull(task, "task");
    Objects.requireNonNull(now, "now");
    if (route.status() != TenantRouteStatus.DRAINING) {
      route.beginDrain();
    }
    if (task.status() == TenantMigrationStatus.PLANNED) {
      task.beginDrain(now);
    }
    persistStepSucceeded(task, STEP_DRAIN_ROUTE, 1, now);
  }

  public void startCopyAndVerify(TenantRoute route, TenantMigrationTask task, Instant now) {
    Objects.requireNonNull(route, "route");
    Objects.requireNonNull(task, "task");
    Objects.requireNonNull(now, "now");
    if (route.status() != TenantRouteStatus.MIGRATING) {
      route.beginMigration();
    }
    if (task.status() == TenantMigrationStatus.DRAINING) {
      task.beginCopy(now);
    }
    if (task.status() == TenantMigrationStatus.COPYING) {
      task.beginVerify(now);
    }
    persistStepSucceeded(task, STEP_COPY_AND_VERIFY, 2, now);
  }

  public TenantRouteChangedEvent switchAndComplete(
      String eventId,
      Tenant tenant,
      TenantRoute route,
      TenantMigrationTask task,
      TenantRouteType targetRouteType,
      String targetSchema,
      String targetRegion,
      String targetStorageNamespace,
      String targetSearchNamespace,
      String reason,
      long operatorId,
      Instant now) {
    Objects.requireNonNull(task, "task");
    Objects.requireNonNull(now, "now");
    AtomicReference<TenantRouteChangedEvent> emitted = new AtomicReference<>();
    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_DRAIN_ROUTE,
            1,
            ctx -> {
              if (route.status() == TenantRouteStatus.ACTIVE) {
                route.beginDrain();
              }
              if (task.status() == TenantMigrationStatus.PLANNED) {
                task.beginDrain(now);
              }
              return SagaStepResult.completed();
            },
            ctx -> restoreActiveRoute(route, task, "DRAIN_ABORTED", now)),
        new SagaDefinition.Step(
            STEP_COPY_AND_VERIFY,
            2,
            ctx -> {
              if (route.status() != TenantRouteStatus.MIGRATING) {
                route.beginMigration();
              }
              if (task.status() == TenantMigrationStatus.DRAINING) {
                task.beginCopy(now);
              }
              if (task.status() == TenantMigrationStatus.COPYING) {
                task.beginVerify(now);
              }
              return SagaStepResult.completed();
            },
            ctx -> restoreActiveRoute(route, task, "COPY_ABORTED", now)),
        new SagaDefinition.Step(
            STEP_SWITCH_AND_COMPLETE,
            3,
            ctx -> {
              TenantRouteChangedEvent event = routeChangeService.changeRoute(
                  eventId, tenant, route, targetRouteType, task.targetDatasourceKey(),
                  targetSchema, targetRegion, targetStorageNamespace, targetSearchNamespace,
                  reason, operatorId, now);
              task.markSwitched(now);
              task.complete(now);
              emitted.set(event);
              return SagaStepResult.completed();
            },
            null));

    SagaInstance instance = withConnection(conn -> sagaExecutor.advance(
        conn, definition, task.tenantId().value(), migrationSagaKey(task.taskId()),
        toJson(new MigrationPayload(
            task.tenantId().value(), task.taskId(), task.sourceDatasourceKey(),
            task.targetDatasourceKey(), null))));
    if (instance.status() != SagaStatus.COMPLETED) {
      throw new IllegalStateException(
          "Tenant migration saga did not complete: status=" + instance.status());
    }
    return emitted.get();
  }

  /**
   * Executes a full durable migration with an injectable verification/cutover hook so transient
   * failures enter {@code RETRY_WAIT}, {@code UNKNOWN} parks in {@code MANUAL_INTERVENTION}, and
   * definitive failures trigger reverse compensation restoring the active route.
   */
  public SagaInstance executeMigration(
      TenantRoute route,
      TenantMigrationTask task,
      MigrationStepHook hook,
      Instant now) {
    Objects.requireNonNull(route, "route");
    Objects.requireNonNull(task, "task");
    Objects.requireNonNull(hook, "hook");
    Objects.requireNonNull(now, "now");
    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_DRAIN_ROUTE,
            1,
            ctx -> {
              SagaStepResult result = hook.run(STEP_DRAIN_ROUTE, ctx);
              if (result.kind() == SagaStepResult.Kind.COMPLETED) {
                if (route.status() == TenantRouteStatus.ACTIVE) {
                  route.beginDrain();
                }
                if (task.status() == TenantMigrationStatus.PLANNED) {
                  task.beginDrain(now);
                }
              }
              return result;
            },
            ctx -> restoreActiveRoute(route, task, "MIGRATION_ABORTED", now)),
        new SagaDefinition.Step(
            STEP_COPY_AND_VERIFY,
            2,
            ctx -> {
              SagaStepResult result = hook.run(STEP_COPY_AND_VERIFY, ctx);
              if (result.kind() == SagaStepResult.Kind.COMPLETED) {
                if (route.status() != TenantRouteStatus.MIGRATING) {
                  route.beginMigration();
                }
                if (task.status() == TenantMigrationStatus.DRAINING) {
                  task.beginCopy(now);
                }
                if (task.status() == TenantMigrationStatus.COPYING) {
                  task.beginVerify(now);
                }
              }
              return result;
            },
            ctx -> {
              if (!task.status().isTerminal() && task.status() != TenantMigrationStatus.FAILED) {
                task.fail("MIGRATION_ABORTED", now);
              }
            }),
        new SagaDefinition.Step(
            STEP_SWITCH_AND_COMPLETE,
            3,
            ctx -> hook.run(STEP_SWITCH_AND_COMPLETE, ctx),
            null));

    return withConnection(conn -> sagaExecutor.advance(
        conn, definition, task.tenantId().value(), migrationSagaKey(task.taskId()),
        toJson(new MigrationPayload(
            task.tenantId().value(), task.taskId(), task.sourceDatasourceKey(),
            task.targetDatasourceKey(), null))));
  }

  /**
   * Durably aborts and rolls back settled migration steps in reverse order via
   * {@link DurableSagaExecutor#compensate}.
   */
  public SagaInstance abortAndRollback(
      TenantRoute route, TenantMigrationTask task, String errorCode, Instant now) {
    Objects.requireNonNull(route, "route");
    Objects.requireNonNull(task, "task");
    Objects.requireNonNull(now, "now");
    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_DRAIN_ROUTE,
            1,
            ctx -> SagaStepResult.completed(),
            ctx -> restoreActiveRoute(route, task, errorCode, now)),
        new SagaDefinition.Step(
            STEP_COPY_AND_VERIFY,
            2,
            ctx -> SagaStepResult.completed(),
            ctx -> {
              if (!task.status().isTerminal() && task.status() != TenantMigrationStatus.FAILED) {
                task.fail(errorCode, now);
              }
            }),
        new SagaDefinition.Step(
            STEP_SWITCH_AND_COMPLETE,
            3,
            ctx -> SagaStepResult.completed(),
            null));

    return withConnection(conn -> {
      sagaStore.createIfAbsent(
          conn, task.tenantId().value(), SAGA_TYPE, migrationSagaKey(task.taskId()),
          toJson(new MigrationPayload(
              task.tenantId().value(), task.taskId(), task.sourceDatasourceKey(),
              task.targetDatasourceKey(), errorCode)),
          now);
      return sagaExecutor.compensate(
          conn, definition, task.tenantId().value(), migrationSagaKey(task.taskId()));
    });
  }

  public Optional<SagaInstance> findSaga(long tenantId, long taskId) {
    return withConnection(conn ->
        sagaStore.findByKey(conn, tenantId, SAGA_TYPE, migrationSagaKey(taskId)));
  }

  /** Returns the durable {@link SagaDefinition} for registration in {@code SagaRecoveryJob}. */
  public SagaDefinition recoveryDefinition() {
    return recoveryDefinition(null);
  }

  public SagaDefinition recoveryDefinition(MigrationStepHook recoveryHook) {
    MigrationStepHook effectiveHook = recoveryHook != null
        ? recoveryHook
        : (step, ctx) -> SagaStepResult.unknown(
            "Tenant migration interrupted at step " + step + "; manual verification required");
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_DRAIN_ROUTE, 1, ctx -> effectiveHook.run(STEP_DRAIN_ROUTE, ctx), null),
        new SagaDefinition.Step(
            STEP_COPY_AND_VERIFY, 2, ctx -> effectiveHook.run(STEP_COPY_AND_VERIFY, ctx), null),
        new SagaDefinition.Step(
            STEP_SWITCH_AND_COMPLETE, 3,
            ctx -> effectiveHook.run(STEP_SWITCH_AND_COMPLETE, ctx), null));
  }

  public static String migrationSagaKey(long taskId) {
    return "migration:" + taskId;
  }

  private void restoreActiveRoute(
      TenantRoute route, TenantMigrationTask task, String errorCode, Instant now) {
    if (!task.status().isTerminal() && task.status() != TenantMigrationStatus.FAILED) {
      task.fail(errorCode, now);
    }
    if (task.status() != TenantMigrationStatus.ROLLED_BACK
        && task.status() != TenantMigrationStatus.COMPLETED) {
      task.rollback(now);
    }
    if (route.status() != TenantRouteStatus.ACTIVE) {
      route.activate();
    }
  }

  private void persistStepSucceeded(
      TenantMigrationTask task, String stepName, int stepSeq, Instant now) {
    withConnection(conn -> {
      SagaInstance instance = sagaStore.createIfAbsent(
          conn, task.tenantId().value(), SAGA_TYPE, migrationSagaKey(task.taskId()),
          toJson(new MigrationPayload(
              task.tenantId().value(), task.taskId(), task.sourceDatasourceKey(),
              task.targetDatasourceKey(), null)),
          now);
      sagaStore.saveStep(conn, new SagaStepRecord(
          instance.id(), task.tenantId().value(), stepName, stepSeq,
          SagaStepStatus.SUCCEEDED, 1, null, now));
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
      throw new IllegalStateException("Durable tenant migration saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize tenant migration payload", ex);
    }
  }
}
