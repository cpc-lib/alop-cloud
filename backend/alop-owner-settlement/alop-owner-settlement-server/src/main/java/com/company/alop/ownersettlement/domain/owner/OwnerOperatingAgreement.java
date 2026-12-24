package com.company.alop.ownersettlement.domain.owner;

import com.company.alop.ownersettlement.api.enums.AgreementStatus;
import com.company.alop.ownersettlement.domain.model.DateRange;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Aggregate root binding an external PropertyOwner to an asset for an operating period
 * {@code [effectiveFrom, effectiveTo)} (INV-OS-6).
 */
public final class OwnerOperatingAgreement {

  private final long id;
  private final long tenantId;
  private final long ownerId;
  private final long assetId;
  private final String agreementNo;
  private final DateRange effectivePeriod;
  private AgreementStatus status;
  private int version;
  private final Instant createdAt;
  private Instant updatedAt;

  public OwnerOperatingAgreement(
      long id,
      long tenantId,
      long ownerId,
      long assetId,
      String agreementNo,
      LocalDate effectiveFrom,
      LocalDate effectiveTo,
      AgreementStatus status,
      int version,
      Instant createdAt,
      Instant updatedAt) {
    if (tenantId <= 0 || ownerId <= 0 || assetId <= 0) {
      throw new IllegalArgumentException("tenantId, ownerId, and assetId must be positive");
    }
    if (agreementNo == null || agreementNo.isBlank()) {
      throw new IllegalArgumentException("agreementNo must not be blank");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.ownerId = ownerId;
    this.assetId = assetId;
    this.agreementNo = agreementNo.trim();
    this.effectivePeriod = new DateRange(effectiveFrom, effectiveTo);
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.version = version;
    this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
  }

  public static OwnerOperatingAgreement create(
      long id,
      long tenantId,
      long ownerId,
      long assetId,
      String agreementNo,
      LocalDate effectiveFrom,
      LocalDate effectiveTo,
      Instant now) {
    return new OwnerOperatingAgreement(
        id, tenantId, ownerId, assetId, agreementNo, effectiveFrom, effectiveTo, AgreementStatus.ACTIVE, 0, now, now);
  }

  public boolean isActive() {
    return this.status == AgreementStatus.ACTIVE;
  }

  public boolean isEffectiveOn(LocalDate businessDate) {
    return isActive() && effectivePeriod.contains(businessDate);
  }

  public boolean conflictsWith(OwnerOperatingAgreement other) {
    Objects.requireNonNull(other, "other must not be null");
    if (!this.isActive() || !other.isActive()) {
      return false;
    }
    return this.tenantId == other.tenantId
        && this.ownerId == other.ownerId
        && this.assetId == other.assetId
        && this.effectivePeriod.overlaps(other.effectivePeriod);
  }

  public void terminate(Instant now) {
    this.status = AgreementStatus.TERMINATED;
    this.version++;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long ownerId() { return ownerId; }
  public long assetId() { return assetId; }
  public String agreementNo() { return agreementNo; }
  public DateRange effectivePeriod() { return effectivePeriod; }
  public LocalDate effectiveFrom() { return effectivePeriod.start(); }
  public LocalDate effectiveTo() { return effectivePeriod.end(); }
  public AgreementStatus status() { return status; }
  public int version() { return version; }
  public Instant createdAt() { return createdAt; }
  public Instant updatedAt() { return updatedAt; }
}
