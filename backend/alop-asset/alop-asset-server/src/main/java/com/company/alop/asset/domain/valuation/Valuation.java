package com.company.alop.asset.domain.valuation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Valuation aggregate capturing an appraised value for an Asset or specific ResourceUnit.
 */
public final class Valuation {

  private final long id;
  private final long tenantId;
  private final long assetId;
  private final Long resourceUnitId;
  private final String valuationNo;
  private final String valuationMethod;
  private final String currency;
  private final String valuator;
  private BigDecimal assessedAmount;
  private Instant valuatedAt;
  private Instant validUntil;
  private ValuationStatus status;
  private int version;

  private Valuation(
      long id,
      long tenantId,
      long assetId,
      Long resourceUnitId,
      String valuationNo,
      String valuationMethod,
      BigDecimal assessedAmount,
      String currency,
      String valuator,
      Instant valuatedAt,
      Instant validUntil,
      ValuationStatus status,
      int version) {
    if (id <= 0 || tenantId <= 0 || assetId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    if (resourceUnitId != null && resourceUnitId <= 0) {
      throw new IllegalArgumentException("resourceUnitId must be positive");
    }
    if (version < 0) {
      throw new IllegalArgumentException("version must not be negative");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.assetId = assetId;
    this.resourceUnitId = resourceUnitId;
    this.valuationNo = required(valuationNo, "valuationNo");
    this.valuationMethod = required(valuationMethod, "valuationMethod");
    this.currency = required(currency, "currency");
    this.valuator = required(valuator, "valuator");
    this.assessedAmount = positiveAmount(assessedAmount);
    this.valuatedAt = valuatedAt;
    this.validUntil = validUntil;
    validateValidityWindow(valuatedAt, validUntil);
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.version = version;
  }

  public static Valuation draft(
      long id,
      long tenantId,
      long assetId,
      Long resourceUnitId,
      String valuationNo,
      String valuationMethod,
      BigDecimal assessedAmount,
      String currency,
      String valuator) {
    return new Valuation(
        id, tenantId, assetId, resourceUnitId, valuationNo, valuationMethod,
        assessedAmount, currency, valuator, null, null, ValuationStatus.DRAFT, 0);
  }

  public static Valuation reconstitute(
      long id,
      long tenantId,
      long assetId,
      Long resourceUnitId,
      String valuationNo,
      String valuationMethod,
      BigDecimal assessedAmount,
      String currency,
      String valuator,
      Instant valuatedAt,
      Instant validUntil,
      ValuationStatus status,
      int version) {
    return new Valuation(
        id, tenantId, assetId, resourceUnitId, valuationNo, valuationMethod,
        assessedAmount, currency, valuator, valuatedAt, validUntil, status, version);
  }

  public void complete(BigDecimal finalAmount, Instant valuatedAt, Instant validUntil) {
    if (status != ValuationStatus.DRAFT) {
      throw new IllegalStateException("INVALID_VALUATION_STATE_TRANSITION");
    }
    Objects.requireNonNull(valuatedAt, "valuatedAt must not be null");
    validateValidityWindow(valuatedAt, validUntil);
    this.assessedAmount = positiveAmount(finalAmount);
    this.valuatedAt = valuatedAt;
    this.validUntil = validUntil;
    this.status = ValuationStatus.COMPLETED;
    this.version++;
  }

  public void supersede() {
    if (status != ValuationStatus.COMPLETED) {
      throw new IllegalStateException("INVALID_VALUATION_STATE_TRANSITION");
    }
    this.status = ValuationStatus.SUPERSEDED;
    this.version++;
  }

  public void cancel() {
    if (status != ValuationStatus.DRAFT) {
      throw new IllegalStateException("INVALID_VALUATION_STATE_TRANSITION");
    }
    this.status = ValuationStatus.CANCELLED;
    this.version++;
  }

  public boolean isValidAt(Instant instant) {
    Objects.requireNonNull(instant, "instant must not be null");
    if (status != ValuationStatus.COMPLETED || valuatedAt == null) {
      return false;
    }
    if (instant.isBefore(valuatedAt)) {
      return false;
    }
    return validUntil == null || !instant.isAfter(validUntil);
  }

  private static void validateValidityWindow(Instant valuatedAt, Instant validUntil) {
    if (valuatedAt != null && validUntil != null && !validUntil.isAfter(valuatedAt)) {
      throw new IllegalArgumentException("validUntil must be after valuatedAt");
    }
  }

  private static BigDecimal positiveAmount(BigDecimal value) {
    Objects.requireNonNull(value, "assessedAmount must not be null");
    if (value.signum() <= 0) {
      throw new IllegalArgumentException("assessedAmount must be positive");
    }
    return value;
  }

  private static String required(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
    return value.trim();
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long assetId() { return assetId; }
  public Long resourceUnitId() { return resourceUnitId; }
  public String valuationNo() { return valuationNo; }
  public String valuationMethod() { return valuationMethod; }
  public String currency() { return currency; }
  public String valuator() { return valuator; }
  public BigDecimal assessedAmount() { return assessedAmount; }
  public Instant valuatedAt() { return valuatedAt; }
  public Instant validUntil() { return validUntil; }
  public ValuationStatus status() { return status; }
  public int version() { return version; }
}
