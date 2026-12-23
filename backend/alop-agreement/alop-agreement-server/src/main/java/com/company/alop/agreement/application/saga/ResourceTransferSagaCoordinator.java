package com.company.alop.agreement.application.saga;

import com.company.alop.agreement.domain.repository.ResourceTransferSagaRepository;
import com.company.alop.agreement.domain.saga.ResourceTransferSaga;
import java.time.Instant;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Coordinates the persisted resource transfer execution Saga. Source occupancy is only moved out
 * after target commit (or explicit emergency policy); failures are persisted for compensation.
 */
public class ResourceTransferSagaCoordinator {

  private final ResourceTransferSagaRepository sagaRepository;
  private final LongSupplier idGenerator;

  public ResourceTransferSagaCoordinator(
      ResourceTransferSagaRepository sagaRepository, LongSupplier idGenerator) {
    this.sagaRepository = Objects.requireNonNull(sagaRepository, "sagaRepository must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  public ResourceTransferSaga start(
      long tenantId, long transferId, long agreementId, long fromResourceUnitId,
      long toResourceUnitId, Instant now) {
    return sagaRepository.findByTransferId(tenantId, transferId)
        .orElseGet(() -> {
          ResourceTransferSaga saga = ResourceTransferSaga.start(
              idGenerator.getAsLong(), tenantId, transferId, agreementId, fromResourceUnitId,
              toResourceUnitId, now);
          sagaRepository.create(saga);
          return saga;
        });
  }

  public boolean commitTarget(ResourceTransferSaga saga, Runnable targetCommit, Instant now) {
    saga.startTargetCommit(now);
    try {
      targetCommit.run();
      saga.markTargetCommitted(now);
      sagaRepository.save(saga);
      return true;
    } catch (RuntimeException ex) {
      saga.fail(ex.getMessage(), now);
      sagaRepository.save(saga);
      return false;
    }
  }

  public boolean moveOutSource(
      ResourceTransferSaga saga, boolean emergencyPolicy, Runnable sourceMoveOut, Instant now) {
    try {
      saga.moveOutSource(emergencyPolicy, now);
      sourceMoveOut.run();
      sagaRepository.save(saga);
      return true;
    } catch (RuntimeException ex) {
      if (saga.status() == ResourceTransferSaga.Status.SOURCE_MOVED_OUT) {
        saga.startCompensation(ex.getMessage(), now);
        sagaRepository.save(saga);
      } else if (saga.status() != ResourceTransferSaga.Status.FAILED
          && saga.status() != ResourceTransferSaga.Status.COMPLETED
          && saga.status() != ResourceTransferSaga.Status.COMPENSATING
          && saga.status() != ResourceTransferSaga.Status.COMPENSATED) {
        saga.fail(ex.getMessage(), now);
        sagaRepository.save(saga);
      }
      return false;
    }
  }

  public void completeRemaining(
      ResourceTransferSaga saga, Runnable targetMoveIn, Runnable occupancySwitch,
      Runnable billingAdjust, Instant now) {
    saga.markTargetMovedIn(now);
    targetMoveIn.run();
    saga.markOccupancySwitched(now);
    occupancySwitch.run();
    saga.markBillingAdjusted(now);
    billingAdjust.run();
    saga.complete(now);
    sagaRepository.save(saga);
  }

  public void fail(ResourceTransferSaga saga, String error, Instant now) {
    saga.fail(error, now);
    sagaRepository.save(saga);
  }
}
