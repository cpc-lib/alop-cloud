package com.company.alop.agreement.domain.saga;

import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/**
 * Persisted execution Saga for ResourceTransfer (ADR-019): target commit -> source move-out ->
 * target move-in -> occupancy switch -> agreement change/billing adjust -> complete. The source
 * is not released before target commit unless an explicit emergency policy is requested.
 */
public class ResourceTransferSaga {

  public enum Status {
    CREATED,
    TARGET_COMMITTING,
    TARGET_COMMITTED,
    SOURCE_MOVED_OUT,
    TARGET_MOVED_IN,
    OCCUPANCY_SWITCHED,
    BILLING_ADJUSTED,
    COMPLETED,
    COMPENSATING,
    COMPENSATED,
    FAILED
  }

  private final long id;
  private final long tenantId;
  private final long transferId;
  private final long agreementId;
  private final long fromResourceUnitId;
  private final long toResourceUnitId;
  private Status status;
  private boolean sourceReleased;
  private String lastError;
  private Instant updatedAt;

  private ResourceTransferSaga(
      long id, long tenantId, long transferId, long agreementId, long fromResourceUnitId,
      long toResourceUnitId, Status status, boolean sourceReleased, String lastError,
      Instant updatedAt) {
    this.id = id;
    this.tenantId = tenantId;
    this.transferId = transferId;
    this.agreementId = agreementId;
    this.fromResourceUnitId = fromResourceUnitId;
    this.toResourceUnitId = toResourceUnitId;
    this.status = status;
    this.sourceReleased = sourceReleased;
    this.lastError = lastError;
    this.updatedAt = updatedAt;
  }

  public static ResourceTransferSaga start(
      long id, long tenantId, long transferId, long agreementId, long fromResourceUnitId,
      long toResourceUnitId, Instant now) {
    if (id <= 0 || tenantId <= 0 || transferId <= 0 || agreementId <= 0
        || fromResourceUnitId <= 0 || toResourceUnitId <= 0) {
      throw new IllegalArgumentException("Transfer saga identifiers must be positive");
    }
    if (fromResourceUnitId == toResourceUnitId) {
      throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_SAME_RESOURCE);
    }
    Objects.requireNonNull(now, "now must not be null");
    return new ResourceTransferSaga(
        id, tenantId, transferId, agreementId, fromResourceUnitId, toResourceUnitId,
        Status.CREATED, false, null, now);
  }

  public static ResourceTransferSaga rehydrate(
      long id, long tenantId, long transferId, long agreementId, long fromResourceUnitId,
      long toResourceUnitId, Status status, boolean sourceReleased, String lastError,
      Instant updatedAt) {
    return new ResourceTransferSaga(
        id, tenantId, transferId, agreementId, fromResourceUnitId, toResourceUnitId, status,
        sourceReleased, lastError, updatedAt);
  }

  public void startTargetCommit(Instant now) {
    expect(Status.CREATED, Status.TARGET_COMMITTING, now);
  }

  public void markTargetCommitted(Instant now) {
    expect(Status.TARGET_COMMITTING, Status.TARGET_COMMITTED, now);
  }

  public void moveOutSource(boolean emergencyPolicy, Instant now) {
    if (status == Status.TARGET_COMMITTING && !emergencyPolicy) {
      throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_INVALID_STATE);
    }
    if (status != Status.TARGET_COMMITTED
        && !(emergencyPolicy && status == Status.TARGET_COMMITTING)) {
      throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_INVALID_STATE);
    }
    this.status = Status.SOURCE_MOVED_OUT;
    this.sourceReleased = true;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void markTargetMovedIn(Instant now) {
    expect(Status.SOURCE_MOVED_OUT, Status.TARGET_MOVED_IN, now);
  }

  public void markOccupancySwitched(Instant now) {
    expect(Status.TARGET_MOVED_IN, Status.OCCUPANCY_SWITCHED, now);
  }

  public void markBillingAdjusted(Instant now) {
    expect(Status.OCCUPANCY_SWITCHED, Status.BILLING_ADJUSTED, now);
  }

  public void complete(Instant now) {
    expect(Status.BILLING_ADJUSTED, Status.COMPLETED, now);
  }

  public void fail(String error, Instant now) {
    if (status == Status.COMPLETED || status == Status.COMPENSATING
        || status == Status.COMPENSATED || status == Status.FAILED) {
      throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_INVALID_STATE);
    }
    this.status = Status.FAILED;
    this.lastError = error;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void startCompensation(String error, Instant now) {
    if (status == Status.CREATED || status == Status.COMPLETED || status == Status.FAILED
        || status == Status.COMPENSATED || status == Status.COMPENSATING) {
      throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_INVALID_STATE);
    }
    this.status = Status.COMPENSATING;
    this.lastError = error;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void markCompensated(Instant now) {
    expect(Status.COMPENSATING, Status.COMPENSATED, now);
  }

  private void expect(Status from, Status to, Instant now) {
    if (status != from) {
      throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_INVALID_STATE);
    }
    this.status = to;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long transferId() { return transferId; }
  public long agreementId() { return agreementId; }
  public long fromResourceUnitId() { return fromResourceUnitId; }
  public long toResourceUnitId() { return toResourceUnitId; }
  public Status status() { return status; }
  public boolean sourceReleased() { return sourceReleased; }
  public String lastError() { return lastError; }
  public Instant updatedAt() { return updatedAt; }
}
