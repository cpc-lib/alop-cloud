package cc.ivera.alop.agreement.application.saga;

import cc.ivera.alop.agreement.domain.repository.ResourceTransferSagaRepository;
import cc.ivera.alop.agreement.domain.saga.ResourceTransferSaga;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaContext;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepRecord;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStepStatus;
import cc.ivera.alop.framework.saga.SagaStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Durable Resource Transfer Saga coordinator consolidated onto {@link DurableSagaExecutor} over
 * {@code saga_instance}/{@code saga_step} alongside {@link ResourceTransferSagaRepository}.
 *
 * <p>Source occupancy is only moved out after target commit (or explicit emergency policy); step
 * checkpoints survive worker crashes and support reverse-order compensation.
 */
public class ResourceTransferSagaCoordinator {

  public static final String SAGA_TYPE = "agreement.resource_transfer";
  public static final String STEP_COMMIT_TARGET = "commit_target";
  public static final String STEP_MOVE_OUT_SOURCE = "move_out_source";
  public static final String STEP_MOVE_IN_TARGET = "move_in_target";
  public static final String STEP_SWITCH_OCCUPANCY = "switch_occupancy";
  public static final String STEP_ADJUST_BILLING = "adjust_billing";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  @FunctionalInterface
  public interface TransferStepHandler {
    SagaStepResult run(String stepName, SagaContext context);
  }

  @FunctionalInterface
  public interface TransferStepCompensator {
    void compensate(String stepName, SagaContext context);
  }

  public record TransferPayload(
      long tenantId,
      long transferId,
      long agreementId,
      long fromResourceUnitId,
      long toResourceUnitId) {}

  private final ResourceTransferSagaRepository sagaRepository;
  private final LongSupplier idGenerator;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public ResourceTransferSagaCoordinator(
      ResourceTransferSagaRepository sagaRepository,
      LongSupplier idGenerator,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.sagaRepository = Objects.requireNonNull(sagaRepository, "sagaRepository must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public ResourceTransferSaga start(
      long tenantId, long transferId, long agreementId, long fromResourceUnitId,
      long toResourceUnitId, Instant now) {
    ResourceTransferSaga saga = sagaRepository.findByTransferId(tenantId, transferId)
        .orElseGet(() -> {
          ResourceTransferSaga created = ResourceTransferSaga.start(
              idGenerator.getAsLong(), tenantId, transferId, agreementId, fromResourceUnitId,
              toResourceUnitId, now);
          sagaRepository.create(created);
          return created;
        });
    withConnection(conn -> sagaStore.createIfAbsent(
        conn, tenantId, SAGA_TYPE, transferSagaKey(transferId),
        toJson(new TransferPayload(
            tenantId, transferId, agreementId, fromResourceUnitId, toResourceUnitId)),
        now));
    return saga;
  }

  public boolean commitTarget(ResourceTransferSaga saga, Runnable targetCommit, Instant now) {
    saga.startTargetCommit(now);
    try {
      targetCommit.run();
      saga.markTargetCommitted(now);
      sagaRepository.save(saga);
      persistStep(saga, STEP_COMMIT_TARGET, 1, SagaStepStatus.SUCCEEDED, null, now, null);
      return true;
    } catch (RuntimeException ex) {
      saga.fail(ex.getMessage(), now);
      sagaRepository.save(saga);
      persistStep(saga, STEP_COMMIT_TARGET, 1, SagaStepStatus.FAILED, ex.getMessage(), now,
          SagaStatus.COMPENSATED);
      return false;
    }
  }

  public boolean moveOutSource(
      ResourceTransferSaga saga, boolean emergencyPolicy, Runnable sourceMoveOut, Instant now) {
    try {
      saga.moveOutSource(emergencyPolicy, now);
      sourceMoveOut.run();
      sagaRepository.save(saga);
      persistStep(saga, STEP_MOVE_OUT_SOURCE, 2, SagaStepStatus.SUCCEEDED, null, now, null);
      return true;
    } catch (RuntimeException ex) {
      if (saga.status() == ResourceTransferSaga.Status.SOURCE_MOVED_OUT) {
        saga.startCompensation(ex.getMessage(), now);
        sagaRepository.save(saga);
        persistStep(saga, STEP_MOVE_OUT_SOURCE, 2, SagaStepStatus.FAILED, ex.getMessage(), now,
            SagaStatus.COMPENSATING);
      } else if (saga.status() != ResourceTransferSaga.Status.FAILED
          && saga.status() != ResourceTransferSaga.Status.COMPLETED
          && saga.status() != ResourceTransferSaga.Status.COMPENSATING
          && saga.status() != ResourceTransferSaga.Status.COMPENSATED) {
        saga.fail(ex.getMessage(), now);
        sagaRepository.save(saga);
        persistStep(saga, STEP_MOVE_OUT_SOURCE, 2, SagaStepStatus.FAILED, ex.getMessage(), now,
            SagaStatus.MANUAL_INTERVENTION);
      }
      return false;
    }
  }

  public void completeRemaining(
      ResourceTransferSaga saga, Runnable targetMoveIn, Runnable occupancySwitch,
      Runnable billingAdjust, Instant now) {
    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(STEP_COMMIT_TARGET, 1, ctx -> SagaStepResult.completed(), null),
        new SagaDefinition.Step(STEP_MOVE_OUT_SOURCE, 2, ctx -> SagaStepResult.completed(), null),
        new SagaDefinition.Step(STEP_MOVE_IN_TARGET, 3, ctx -> {
          saga.markTargetMovedIn(now);
          targetMoveIn.run();
          return SagaStepResult.completed();
        }, null),
        new SagaDefinition.Step(STEP_SWITCH_OCCUPANCY, 4, ctx -> {
          saga.markOccupancySwitched(now);
          occupancySwitch.run();
          return SagaStepResult.completed();
        }, null),
        new SagaDefinition.Step(STEP_ADJUST_BILLING, 5, ctx -> {
          saga.markBillingAdjusted(now);
          billingAdjust.run();
          saga.complete(now);
          sagaRepository.save(saga);
          return SagaStepResult.completed();
        }, null));

    SagaInstance result = withConnection(conn -> sagaExecutor.advance(
        conn, definition, saga.tenantId(), transferSagaKey(saga.transferId()),
        toJson(new TransferPayload(
            saga.tenantId(), saga.transferId(), saga.agreementId(),
            saga.fromResourceUnitId(), saga.toResourceUnitId()))));
    if (result.status() != SagaStatus.COMPLETED) {
      throw new IllegalStateException(
          "Resource transfer saga did not complete: status=" + result.status());
    }
  }

  /**
   * Executes the full 5-step transfer durably through {@link DurableSagaExecutor} with crash
   * resumption, {@code UNKNOWN} parking, and reverse-order compensation.
   */
  public SagaInstance executeTransfer(
      TransferPayload payload,
      TransferStepHandler handler,
      TransferStepCompensator compensator) {
    Objects.requireNonNull(payload, "payload must not be null");
    Objects.requireNonNull(handler, "handler must not be null");
    SagaDefinition definition = recoveryDefinition(handler, compensator);
    return withConnection(conn -> sagaExecutor.advance(
        conn, definition, payload.tenantId(), transferSagaKey(payload.transferId()),
        toJson(payload)));
  }

  public void fail(ResourceTransferSaga saga, String error, Instant now) {
    saga.fail(error, now);
    sagaRepository.save(saga);
    persistStep(saga, STEP_COMMIT_TARGET, 1, SagaStepStatus.FAILED, error, now,
        SagaStatus.MANUAL_INTERVENTION);
  }

  public Optional<SagaInstance> findDurableSaga(long tenantId, long transferId) {
    return withConnection(conn ->
        sagaStore.findByKey(conn, tenantId, SAGA_TYPE, transferSagaKey(transferId)));
  }

  public SagaDefinition recoveryDefinition(
      TransferStepHandler handler, TransferStepCompensator compensator) {
    TransferStepHandler effective = handler != null
        ? handler
        : (step, ctx) -> SagaStepResult.unknown(
            "Resource transfer interrupted at step " + step + "; manual verification required");
    return SagaDefinition.of(
        SAGA_TYPE,
        step(STEP_COMMIT_TARGET, 1, effective, compensator),
        step(STEP_MOVE_OUT_SOURCE, 2, effective, compensator),
        step(STEP_MOVE_IN_TARGET, 3, effective, compensator),
        step(STEP_SWITCH_OCCUPANCY, 4, effective, compensator),
        step(STEP_ADJUST_BILLING, 5, effective, compensator));
  }

  public static String transferSagaKey(long transferId) {
    return "transfer:" + transferId;
  }

  private static SagaDefinition.Step step(
      String name, int seq, TransferStepHandler handler, TransferStepCompensator compensator) {
    return new SagaDefinition.Step(
        name,
        seq,
        ctx -> handler.run(name, ctx),
        compensator == null ? null : ctx -> compensator.compensate(name, ctx));
  }

  private void persistStep(
      ResourceTransferSaga saga,
      String stepName,
      int stepSeq,
      SagaStepStatus stepStatus,
      String error,
      Instant now,
      SagaStatus targetInstanceStatus) {
    withConnection(conn -> {
      SagaInstance instance = sagaStore.createIfAbsent(
          conn, saga.tenantId(), SAGA_TYPE, transferSagaKey(saga.transferId()),
          toJson(new TransferPayload(
              saga.tenantId(), saga.transferId(), saga.agreementId(),
              saga.fromResourceUnitId(), saga.toResourceUnitId())),
          now);
      sagaStore.saveStep(conn, new SagaStepRecord(
          instance.id(), saga.tenantId(), stepName, stepSeq,
          stepStatus, 1, error, now));
      if (targetInstanceStatus != null && instance.status() != targetInstanceStatus) {
        sagaStore.transition(conn, saga.tenantId(), instance.id(),
            instance.status(), targetInstanceStatus, instance.attemptCount() + 1,
            error, null, now);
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
      throw new IllegalStateException("Durable resource transfer saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize resource transfer saga payload", ex);
    }
  }
}
