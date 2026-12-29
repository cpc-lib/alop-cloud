package cc.ivera.alop.operations.application.saga;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.operations.api.enums.RenovationStatus;
import cc.ivera.alop.operations.application.command.OperationsEventPublisher;
import cc.ivera.alop.operations.domain.conflicttask.ConflictTask;
import cc.ivera.alop.operations.domain.event.RenovationCompletedEvent;
import cc.ivera.alop.operations.domain.event.RenovationStartedEvent;
import cc.ivera.alop.operations.domain.model.OperationsErrors;
import cc.ivera.alop.operations.domain.renovation.RenovationOrder;
import cc.ivera.alop.operations.domain.repository.ConflictTaskRepository;
import cc.ivera.alop.operations.domain.repository.RenovationRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

/**
 * Durable Saga coordinator for renovation schedule blocking, conflict task escalation, and
 * completion release through {@link DurableSagaExecutor}.
 *
 * <p>{@code UNKNOWN} schedule outcomes park in {@code MANUAL_INTERVENTION} with zero blind retries
 * and are never treated as released.
 */
public class RenovationConflictSagaCoordinator {

  public static final String SAGA_TYPE_START = "operations.renovation_start";
  public static final String SAGA_TYPE_COMPLETE = "operations.renovation_complete";
  public static final String STEP_BLOCK_SCHEDULE = "block_renovation_schedule";
  public static final String STEP_START_RENOVATION = "start_renovation_order";
  public static final String STEP_COMPLETE_RENOVATION = "complete_renovation_order";
  public static final String STEP_RELEASE_SCHEDULE = "release_renovation_schedule";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public record RenovationStartPayload(
      long tenantId,
      long renovationOrderId,
      long conflictTaskId,
      String taskNo,
      boolean conflictDetected) {

    RenovationStartPayload withConflictDetected() {
      return new RenovationStartPayload(tenantId, renovationOrderId, conflictTaskId, taskNo, true);
    }
  }

  public record RenovationCompletePayload(long tenantId, long renovationOrderId) {}

  private final RenovationRepository renovations;
  private final ConflictTaskRepository conflictTasks;
  private final ScheduleBlockPort scheduleBlockPort;
  private final OperationsEventPublisher publisher;
  private final Clock clock;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public RenovationConflictSagaCoordinator(
      RenovationRepository renovations,
      ConflictTaskRepository conflictTasks,
      ScheduleBlockPort scheduleBlockPort,
      OperationsEventPublisher publisher,
      Clock clock,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.renovations = Objects.requireNonNull(renovations, "renovations must not be null");
    this.conflictTasks = Objects.requireNonNull(conflictTasks, "conflictTasks must not be null");
    this.scheduleBlockPort = Objects.requireNonNull(scheduleBlockPort, "scheduleBlockPort must not be null");
    this.publisher = publisher == null ? OperationsEventPublisher.noop() : publisher;
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public Optional<ConflictTask> startWithScheduleBlock(
      long tenantId, long renovationOrderId, long conflictTaskId, String taskNo) {
    RenovationOrder order = renovations.findRenovation(tenantId, renovationOrderId)
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
    if (order.status != RenovationStatus.APPROVED) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    String sagaKey = startSagaKey(renovationOrderId, conflictTaskId);
    AtomicReference<ConflictTask> conflictRef = new AtomicReference<>();
    AtomicReference<BusinessException> bizErr = new AtomicReference<>();
    SagaDefinition definition = buildStartDefinition(conflictRef, bizErr);
    RenovationStartPayload payload =
        new RenovationStartPayload(tenantId, renovationOrderId, conflictTaskId, taskNo, false);

    withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenantId, sagaKey, toJson(payload)));

    if (bizErr.get() != null) {
      throw bizErr.get();
    }
    return Optional.ofNullable(conflictRef.get());
  }

  public void completeAndRelease(long tenantId, long renovationOrderId) {
    renovations.findRenovation(tenantId, renovationOrderId)
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
    String sagaKey = completeSagaKey(renovationOrderId);
    AtomicReference<BusinessException> bizErr = new AtomicReference<>();
    SagaDefinition definition = buildCompleteDefinition(bizErr);
    RenovationCompletePayload payload = new RenovationCompletePayload(tenantId, renovationOrderId);

    withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenantId, sagaKey, toJson(payload)));

    if (bizErr.get() != null) {
      throw bizErr.get();
    }
  }

  public Optional<SagaInstance> findStartSaga(long tenantId, long renovationOrderId, long conflictTaskId) {
    return withConnection(conn ->
        sagaStore.findByKey(conn, tenantId, SAGA_TYPE_START, startSagaKey(renovationOrderId, conflictTaskId)));
  }

  public Optional<SagaInstance> findCompleteSaga(long tenantId, long renovationOrderId) {
    return withConnection(conn ->
        sagaStore.findByKey(conn, tenantId, SAGA_TYPE_COMPLETE, completeSagaKey(renovationOrderId)));
  }

  public List<SagaDefinition> recoveryDefinitions() {
    return List.of(
        buildStartDefinition(new AtomicReference<>(), new AtomicReference<>()),
        buildCompleteDefinition(new AtomicReference<>()));
  }

  public static String startSagaKey(long renovationOrderId, long conflictTaskId) {
    return "ren-start:" + renovationOrderId + ":" + conflictTaskId;
  }

  public static String completeSagaKey(long renovationOrderId) {
    return "ren-complete:" + renovationOrderId;
  }

  private SagaDefinition buildStartDefinition(
      AtomicReference<ConflictTask> conflictRef,
      AtomicReference<BusinessException> bizErr) {
    return SagaDefinition.of(
        SAGA_TYPE_START,
        new SagaDefinition.Step(
            STEP_BLOCK_SCHEDULE,
            1,
            ctx -> {
              RenovationStartPayload p = fromJson(ctx.payloadJson(), RenovationStartPayload.class);
              RenovationOrder order = renovations.findRenovation(p.tenantId(), p.renovationOrderId())
                  .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
              ScheduleBlockPort.Outcome outcome = scheduleBlockPort.block(
                  p.tenantId(), order.resourceUnitId, order.id, "RENOVATION");
              if (outcome == ScheduleBlockPort.Outcome.CONFLICT) {
                ConflictTask task = ConflictTask.create(
                    p.conflictTaskId(), p.tenantId(), p.taskNo(), order.resourceUnitId,
                    "RENOVATION", order.id, order.startTime, order.endTime);
                conflictTasks.save(task);
                conflictRef.set(task);
                return SagaStepResult.completedWithPayload(toJson(p.withConflictDetected()));
              }
              if (outcome == ScheduleBlockPort.Outcome.UNKNOWN) {
                return SagaStepResult.unknown("Schedule block returned UNKNOWN; manual reconciliation required");
              }
              return SagaStepResult.completed();
            },
            ctx -> {
              RenovationStartPayload p = fromJson(ctx.payloadJson(), RenovationStartPayload.class);
              if (!p.conflictDetected()) {
                renovations.findRenovation(p.tenantId(), p.renovationOrderId())
                    .ifPresent(order -> {
                      ScheduleBlockPort.Outcome rel =
                          scheduleBlockPort.release(p.tenantId(), order.resourceUnitId, order.id);
                      if (rel == ScheduleBlockPort.Outcome.UNKNOWN) {
                        throw new IllegalStateException("Schedule release during compensation returned UNKNOWN");
                      }
                    });
              }
            }),
        new SagaDefinition.Step(
            STEP_START_RENOVATION,
            2,
            ctx -> {
              RenovationStartPayload p = fromJson(ctx.payloadJson(), RenovationStartPayload.class);
              if (p.conflictDetected()) {
                return SagaStepResult.completed();
              }
              try {
                RenovationOrder order = renovations.findRenovation(p.tenantId(), p.renovationOrderId())
                    .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
                if (order.status == RenovationStatus.APPROVED) {
                  order.start();
                  renovations.save(order);
                }
                Instant now = clock.instant();
                publisher.publish(List.of(new RenovationStartedEvent(
                    order.id, order.tenantId, order.renovationNo, order.resourceUnitId,
                    order.startTime, order.endTime, now)));
                return SagaStepResult.completed();
              } catch (BusinessException ex) {
                bizErr.set(ex);
                return SagaStepResult.compensate(ex.error().code());
              }
            },
            null));
  }

  private SagaDefinition buildCompleteDefinition(AtomicReference<BusinessException> bizErr) {
    return SagaDefinition.of(
        SAGA_TYPE_COMPLETE,
        new SagaDefinition.Step(
            STEP_COMPLETE_RENOVATION,
            1,
            ctx -> {
              RenovationCompletePayload p = fromJson(ctx.payloadJson(), RenovationCompletePayload.class);
              try {
                RenovationOrder order = renovations.findRenovation(p.tenantId(), p.renovationOrderId())
                    .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
                if (order.status != RenovationStatus.COMPLETED) {
                  order.complete();
                  renovations.save(order);
                }
                return SagaStepResult.completed();
              } catch (BusinessException ex) {
                bizErr.set(ex);
                return SagaStepResult.compensate(ex.error().code());
              }
            },
            null),
        new SagaDefinition.Step(
            STEP_RELEASE_SCHEDULE,
            2,
            ctx -> {
              RenovationCompletePayload p = fromJson(ctx.payloadJson(), RenovationCompletePayload.class);
              RenovationOrder order = renovations.findRenovation(p.tenantId(), p.renovationOrderId())
                  .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
              ScheduleBlockPort.Outcome rel =
                  scheduleBlockPort.release(p.tenantId(), order.resourceUnitId, order.id);
              if (rel == ScheduleBlockPort.Outcome.UNKNOWN) {
                return SagaStepResult.unknown("Schedule release returned UNKNOWN; never assume released");
              }
              Instant now = clock.instant();
              publisher.publish(List.of(new RenovationCompletedEvent(
                  order.id, order.tenantId, order.renovationNo, order.resourceUnitId, now)));
              return SagaStepResult.completed();
            },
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
      throw new IllegalStateException("Durable renovation saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize renovation saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize renovation saga payload", ex);
    }
  }
}
