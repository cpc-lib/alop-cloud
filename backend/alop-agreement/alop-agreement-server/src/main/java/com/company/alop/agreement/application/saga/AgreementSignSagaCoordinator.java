package com.company.alop.agreement.application.saga;

import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.repository.AgreementSignSagaRepository;
import com.company.alop.agreement.domain.saga.AgreementSignSaga;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Persistent sign Saga coordinator: Asset CommitReservation -> Agreement SIGNED; local failure
 * enters COMPENSATING and calls idempotent release. UNKNOWN asset outcome is never blindly retried.
 */
public class AgreementSignSagaCoordinator {

  private final AgreementSignSagaRepository sagaRepository;
  private final ReservationCommitPort reservationPort;
  private final LongSupplier idGenerator;

  public AgreementSignSagaCoordinator(
      AgreementSignSagaRepository sagaRepository,
      ReservationCommitPort reservationPort,
      LongSupplier idGenerator) {
    this.sagaRepository = Objects.requireNonNull(sagaRepository, "sagaRepository must not be null");
    this.reservationPort = Objects.requireNonNull(reservationPort, "reservationPort must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  public AgreementSignSaga startOrResume(
      long tenantId, long agreementId, long reservationId, String requestId, Instant now) {
    return sagaRepository.findByRequestId(tenantId, requestId)
        .orElseGet(() -> {
          AgreementSignSaga saga = AgreementSignSaga.start(
              idGenerator.getAsLong(), tenantId, agreementId, reservationId, requestId, now);
          sagaRepository.create(saga);
          return saga;
        });
  }

  /** Advances asset commit / UNKNOWN resolution; safe to call repeatedly. */
  public AgreementSignSaga advance(AgreementSignSaga saga, Instant now) {
    if (saga.status() == AgreementSignSaga.Status.PREPARING) {
      saga.requestAssetCommit(now);
      ReservationCommitPort.Result result = reservationPort.commitReservation(
          saga.tenantId(), saga.reservationId(), saga.agreementId(), saga.requestId());
      switch (result) {
        case COMMITTED -> saga.resolveAssetCommitted(now);
        case UNKNOWN -> saga.markAssetCommitUnknown("ASSET_COMMIT_UNKNOWN", now);
        case FAILED -> {
          saga.markAssetCommitUnknown("ASSET_COMMIT_FAILED", now);
          saga.resolveAssetNotApplied("ASSET_COMMIT_FAILED", now);
        }
      }
      sagaRepository.save(saga);
      return saga;
    }
    if (saga.status() == AgreementSignSaga.Status.ASSET_COMMIT_UNKNOWN) {
      // Resolve via query before any retry; no blind commit retry.
      ReservationCommitPort.Result query = reservationPort.queryCommitStatus(
          saga.tenantId(), saga.reservationId(), saga.requestId());
      if (query == ReservationCommitPort.Result.COMMITTED) {
        saga.resolveAssetCommitted(now);
      } else if (query == ReservationCommitPort.Result.FAILED) {
        saga.resolveAssetNotApplied("ASSET_NOT_COMMITTED", now);
      }
      sagaRepository.save(saga);
      return saga;
    }
    if (saga.status() == AgreementSignSaga.Status.ASSET_COMMIT_REQUESTED) {
      saga.retryAssetCommit(now);
      sagaRepository.save(saga);
    }
    return saga;
  }

  /**
   * Runs local agreement commit after asset is committed. On local failure marks COMPENSATING and
   * releases the committed reservation idempotently; returns false when compensation happened.
   */
  public boolean commitLocalSign(AgreementSignSaga saga, Runnable localCommit, Instant now) {
    if (saga.status() != AgreementSignSaga.Status.ASSET_COMMITTED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }
    try {
      localCommit.run();
      saga.markSigned(now);
      sagaRepository.save(saga);
      return true;
    } catch (RuntimeException ex) {
      saga.markLocalCommitFailed(ex.getMessage(), now);
      sagaRepository.save(saga);
      compensate(saga, now);
      return false;
    }
  }

  public void compensate(AgreementSignSaga saga, Instant now) {
    if (saga.status() != AgreementSignSaga.Status.COMPENSATING) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }
    reservationPort.releaseCommittedReservation(
        saga.tenantId(), saga.reservationId(), saga.requestId());
    saga.markCompensated(now);
    sagaRepository.save(saga);
  }
}
