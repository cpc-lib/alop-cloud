package com.company.alop.ownersettlement.domain.owner;

import com.company.alop.ownersettlement.api.enums.OwnerStatus;
import com.company.alop.ownersettlement.api.enums.OwnerType;
import java.time.Instant;
import java.util.Objects;

/** Aggregate root representing an external property owner master record. */
public final class PropertyOwner {

  private final long id;
  private final long tenantId;
  private final String ownerNo;
  private final OwnerType ownerType;
  private String ownerName;
  private String taxNo;
  private OwnerStatus status;
  private int version;
  private final Instant createdAt;
  private Instant updatedAt;

  public PropertyOwner(
      long id,
      long tenantId,
      String ownerNo,
      OwnerType ownerType,
      String ownerName,
      String taxNo,
      OwnerStatus status,
      int version,
      Instant createdAt,
      Instant updatedAt) {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (ownerNo == null || ownerNo.isBlank()) {
      throw new IllegalArgumentException("ownerNo must not be blank");
    }
    if (ownerName == null || ownerName.isBlank()) {
      throw new IllegalArgumentException("ownerName must not be blank");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.ownerNo = ownerNo.trim();
    this.ownerType = Objects.requireNonNull(ownerType, "ownerType must not be null");
    this.ownerName = ownerName.trim();
    this.taxNo = (taxNo == null || taxNo.isBlank()) ? null : taxNo.trim();
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.version = version;
    this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
  }

  public static PropertyOwner create(
      long id, long tenantId, String ownerNo, OwnerType ownerType, String ownerName, String taxNo, Instant now) {
    return new PropertyOwner(id, tenantId, ownerNo, ownerType, ownerName, taxNo, OwnerStatus.ACTIVE, 0, now, now);
  }

  public boolean isActive() {
    return this.status == OwnerStatus.ACTIVE;
  }

  public void updateProfile(String newName, String newTaxNo, Instant now) {
    if (newName == null || newName.isBlank()) {
      throw new IllegalArgumentException("ownerName must not be blank");
    }
    this.ownerName = newName.trim();
    this.taxNo = (newTaxNo == null || newTaxNo.isBlank()) ? null : newTaxNo.trim();
    this.version++;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void changeStatus(OwnerStatus newStatus, Instant now) {
    this.status = Objects.requireNonNull(newStatus, "newStatus must not be null");
    this.version++;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String ownerNo() { return ownerNo; }
  public OwnerType ownerType() { return ownerType; }
  public String ownerName() { return ownerName; }
  public String taxNo() { return taxNo; }
  public OwnerStatus status() { return status; }
  public int version() { return version; }
  public Instant createdAt() { return createdAt; }
  public Instant updatedAt() { return updatedAt; }
}
