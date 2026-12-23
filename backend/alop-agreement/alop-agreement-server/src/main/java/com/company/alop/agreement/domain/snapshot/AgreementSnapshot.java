package com.company.alop.agreement.domain.snapshot;

import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** Immutable signed snapshot row; signed payloads can never be mutated. */
public final class AgreementSnapshot {

  public static final String TYPE_SIGNED = "SIGNED";
  public static final String TYPE_MOVE_IN = "MOVE_IN";
  public static final String TYPE_MOVE_OUT = "MOVE_OUT";

  private final long id;
  private final long tenantId;
  private final long agreementId;
  private final int snapshotVersion;
  private final String snapshotType;
  private final String payloadJson;
  private final Instant createdAt;

  private AgreementSnapshot(
      long id, long tenantId, long agreementId, int snapshotVersion, String snapshotType,
      String payloadJson, Instant createdAt) {
    this.id = id;
    this.tenantId = tenantId;
    this.agreementId = agreementId;
    this.snapshotVersion = snapshotVersion;
    this.snapshotType = snapshotType;
    this.payloadJson = payloadJson;
    this.createdAt = createdAt;
  }

  public static AgreementSnapshot create(
      long id, long tenantId, long agreementId, int snapshotVersion, String snapshotType,
      String payloadJson, Instant now) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0 || snapshotVersion <= 0) {
      throw new IllegalArgumentException("Snapshot identifiers/version must be positive");
    }
    if (snapshotType == null || snapshotType.isBlank()) {
      throw new IllegalArgumentException("snapshotType must not be blank");
    }
    if (payloadJson == null || payloadJson.isBlank()) {
      throw new IllegalArgumentException("payloadJson must not be blank");
    }
    Objects.requireNonNull(now, "now must not be null");
    return new AgreementSnapshot(
        id, tenantId, agreementId, snapshotVersion, snapshotType.trim().toUpperCase(),
        payloadJson, now);
  }

  /** Attempting to mutate an already signed snapshot fails closed. */
  public void assertMutableForChange() {
    if (TYPE_SIGNED.equals(snapshotType)) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SNAPSHOT_IMMUTABLE);
    }
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long agreementId() { return agreementId; }
  public int snapshotVersion() { return snapshotVersion; }
  public String snapshotType() { return snapshotType; }
  public String payloadJson() { return payloadJson; }
  public Instant createdAt() { return createdAt; }
}
