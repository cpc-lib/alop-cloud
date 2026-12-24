package com.company.alop.asset.domain.offering;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Commercial offering defining pricing, duration constraints, and validity window for a ResourceUnit.
 */
public final class Offering {

  private final long id;
  private final long tenantId;
  private final long resourceUnitId;
  private final String offeringType;
  private final String currency;
  private final BigDecimal basePrice;
  private final BigDecimal guidancePrice;
  private final BigDecimal minimumPrice;
  private final Instant validFrom;
  private final Instant validTo;
  private final Long minDurationMinutes;
  private final Long maxDurationMinutes;
  private OfferingStatus status;
  private int version;

  public Offering(
      long id,
      long tenantId,
      long resourceUnitId,
      String offeringType,
      String currency,
      BigDecimal basePrice,
      BigDecimal guidancePrice,
      BigDecimal minimumPrice,
      Instant validFrom,
      Instant validTo,
      Long minDurationMinutes,
      Long maxDurationMinutes,
      OfferingStatus status,
      int version) {
    if (id <= 0 || tenantId <= 0 || resourceUnitId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    if (offeringType == null || offeringType.isBlank()) {
      throw new IllegalArgumentException("offeringType must not be blank");
    }
    if (currency == null || currency.isBlank()) {
      throw new IllegalArgumentException("currency must not be blank");
    }
    Objects.requireNonNull(basePrice, "basePrice must not be null");
    if (basePrice.signum() <= 0) {
      throw new IllegalArgumentException("basePrice must be positive");
    }
    if (guidancePrice != null && guidancePrice.signum() <= 0) {
      throw new IllegalArgumentException("guidancePrice must be positive");
    }
    if (minimumPrice != null && minimumPrice.signum() <= 0) {
      throw new IllegalArgumentException("minimumPrice must be positive");
    }
    BigDecimal effectivePrice = guidancePrice != null ? guidancePrice : basePrice;
    if (minimumPrice != null && minimumPrice.compareTo(effectivePrice) > 0) {
      throw new IllegalArgumentException("minimumPrice must not exceed authoritative price");
    }
    Objects.requireNonNull(validFrom, "validFrom must not be null");
    if (validTo != null && !validTo.isAfter(validFrom)) {
      throw new IllegalArgumentException("validTo must be after validFrom");
    }
    if (minDurationMinutes != null && minDurationMinutes <= 0) {
      throw new IllegalArgumentException("minDurationMinutes must be positive");
    }
    if (maxDurationMinutes != null && maxDurationMinutes <= 0) {
      throw new IllegalArgumentException("maxDurationMinutes must be positive");
    }
    if (minDurationMinutes != null && maxDurationMinutes != null && minDurationMinutes > maxDurationMinutes) {
      throw new IllegalArgumentException("minDurationMinutes must not exceed maxDurationMinutes");
    }
    if (version < 0) {
      throw new IllegalArgumentException("version must not be negative");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.resourceUnitId = resourceUnitId;
    this.offeringType = offeringType.trim();
    this.currency = currency.trim();
    this.basePrice = basePrice;
    this.guidancePrice = guidancePrice;
    this.minimumPrice = minimumPrice;
    this.validFrom = validFrom;
    this.validTo = validTo;
    this.minDurationMinutes = minDurationMinutes;
    this.maxDurationMinutes = maxDurationMinutes;
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.version = version;
  }

  public void activate() {
    if (status != OfferingStatus.DRAFT && status != OfferingStatus.PAUSED) {
      throw new IllegalStateException("INVALID_OFFERING_STATE_TRANSITION");
    }
    this.status = OfferingStatus.ACTIVE;
    this.version++;
  }

  public void pause() {
    if (status != OfferingStatus.ACTIVE) {
      throw new IllegalStateException("INVALID_OFFERING_STATE_TRANSITION");
    }
    this.status = OfferingStatus.PAUSED;
    this.version++;
  }

  public void expire() {
    if (status != OfferingStatus.ACTIVE && status != OfferingStatus.PAUSED) {
      throw new IllegalStateException("INVALID_OFFERING_STATE_TRANSITION");
    }
    this.status = OfferingStatus.EXPIRED;
    this.version++;
  }

  public void close() {
    if (status == OfferingStatus.CLOSED) {
      throw new IllegalStateException("INVALID_OFFERING_STATE_TRANSITION");
    }
    this.status = OfferingStatus.CLOSED;
    this.version++;
  }

  public boolean isActiveAt(Instant start, Instant end) {
    Objects.requireNonNull(start, "start must not be null");
    Objects.requireNonNull(end, "end must not be null");
    if (!end.isAfter(start) || status != OfferingStatus.ACTIVE) {
      return false;
    }
    if (start.isBefore(validFrom)) {
      return false;
    }
    if (validTo != null && end.isAfter(validTo)) {
      return false;
    }
    return supportsDuration(Duration.between(start, end).toMinutes());
  }

  public boolean supportsDuration(long durationMinutes) {
    if (durationMinutes <= 0) {
      return false;
    }
    if (minDurationMinutes != null && durationMinutes < minDurationMinutes) {
      return false;
    }
    return maxDurationMinutes == null || durationMinutes <= maxDurationMinutes;
  }

  public BigDecimal authoritativePrice() {
    return guidancePrice != null ? guidancePrice : basePrice;
  }

  public boolean meetsMinimumPrice(BigDecimal proposedPrice) {
    if (proposedPrice == null || proposedPrice.signum() <= 0) {
      return false;
    }
    return minimumPrice == null || proposedPrice.compareTo(minimumPrice) >= 0;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long resourceUnitId() { return resourceUnitId; }
  public String offeringType() { return offeringType; }
  public String currency() { return currency; }
  public BigDecimal basePrice() { return basePrice; }
  public BigDecimal guidancePrice() { return guidancePrice; }
  public BigDecimal minimumPrice() { return minimumPrice; }
  public Instant validFrom() { return validFrom; }
  public Instant validTo() { return validTo; }
  public Long minDurationMinutes() { return minDurationMinutes; }
  public Long maxDurationMinutes() { return maxDurationMinutes; }
  public OfferingStatus status() { return status; }
  public int version() { return version; }
}
