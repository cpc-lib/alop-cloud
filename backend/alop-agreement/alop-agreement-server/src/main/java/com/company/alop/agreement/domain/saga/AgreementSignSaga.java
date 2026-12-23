package com.company.alop.agreement.domain.saga;

import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/**
 * Persisted sign Saga (ADR-006). Asset commit failure compensation never deletes occupancy; it
 * calls the idempotent ReleaseCommittedReservation endpoint. UNKNOWN asset results require an
 * explicit resolution and cannot be blindly retried.
 */
public class AgreementSignSaga {

  public enum Status {
    PREPARING,
    ASSET_COMMIT_REQUESTED,
    ASSET_COMMIT_UNKNOWN,
    ASSET_COMMITTED,
    SIGNED,
    COMPENSATING,
    COMPENSATED,
    FAILED
  }

  private final long id;
  private final long tenantId;
  private final long agreementId;
  private final long reservationId;
  private final String requestId;
  private Status status;
  private int retryCount;
  private String lastError;
  private Instant updatedAt;

  private AgreementSignSaga(
      long id, long tenantId, long agreementId, long reservationId, String requestId,
      Status status, int retryCount, String lastError, Instant updatedAt) {
    this.id = id;
    this.tenantId = tenantId;
    this.agreementId = agreementId;
    this.reservationId = reservationId;
    this.requestId = requestId;
    this.status = status;
    this.retryCount = retryCount;
    this.lastError = lastError;
    this.updatedAt = updatedAt;
  }

  public static AgreementSignSaga start(
      long id, long tenantId, long agreementId, long reservationId, String requestId, Instant now) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0 || reservationId <= 0) {
      throw new IllegalArgumentException("Sign saga identifiers must be positive");
    }
    if (requestId == null || requestId.isBlank()) {
      throw new IllegalArgumentException("requestId must not be blank");
    }
    Objects.requireNonNull(now, "now must not be null");
    return new AgreementSignSaga(
        id, tenantId, agreementId, reservationId, requestId.trim(), Status.PREPARING, 0, null, now);
  }

  public static AgreementSignSaga rehydrate(
      long id, long tenantId, long agreementId, long reservationId, String requestId,
      Status status, int retryCount, String lastError, Instant updatedAt) {
    return new AgreementSignSaga(
        id, tenantId, agreementId, reservationId, requestId, status, retryCount, lastError,
        updatedAt);
  }

  public void requestAssetCommit(Instant now) {
    if (status == Status.ASSET_COMMIT_UNKNOWN) {
      // Must resolve UNKNOWN through the query path before any further call.
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }
    if (status != Status.PREPARING) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }
    this.status = Status.ASSET_COMMIT_REQUESTED;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  /** Idempotent retry of a commit request whose outcome is not UNKNOWN (same requestId). */
  public void retryAssetCommit(Instant now) {
    if (status != Status.ASSET_COMMIT_REQUESTED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }
    this.retryCount++;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void markAssetCommitUnknown(String error, Instant now) {
    if (status != Status.ASSET_COMMIT_REQUESTED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }
    this.status = Status.ASSET_COMMIT_UNKNOWN;
    this.lastError = error;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void resolveAssetCommitted(Instant now) {
    if (status != Status.ASSET_COMMIT_UNKNOWN && status != Status.ASSET_COMMIT_REQUESTED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }
    this.status = Status.ASSET_COMMITTED;
    this.lastError = null;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void resolveAssetNotApplied(String error, Instant now) {
    if (status != Status.ASSET_COMMIT_UNKNOWN) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }
    this.status = Status.FAILED;
    this.lastError = error;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void markSigned(Instant now) {
    if (status != Status.ASSET_COMMITTED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }
    this.status = Status.SIGNED;
    this.lastError = null;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  /** Asset already committed but agreement local commit failed -> enter compensating path. */
  public void markLocalCommitFailed(String error, Instant now) {
    if (status != Status.ASSET_COMMITTED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }
    this.status = Status.COMPENSATING;
    this.lastError = error;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void markCompensated(Instant now) {
    if (status != Status.COMPENSATING) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }
    this.status = Status.COMPENSATED;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public boolean canRetryAssetCommit() {
    return status == Status.ASSET_COMMIT_REQUESTED;
  }

  public boolean requiresAssetQuery() {
    return status == Status.ASSET_COMMIT_UNKNOWN;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long agreementId() { return agreementId; }
  public long reservationId() { return reservationId; }
  public String requestId() { return requestId; }
  public Status status() { return status; }
  public int retryCount() { return retryCount; }
  public String lastError() { return lastError; }
  public Instant updatedAt() { return updatedAt; }
}
