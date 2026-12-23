package com.company.alop.agreement.domain.item;

import com.company.alop.agreement.domain.model.AgreementPeriod;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;

/**
 * Effective-dated agreement item. Signed rows are never deleted; changes terminate the previous
 * effective row and append a new one (V6.3 property/utility/parking snapshot fields included).
 */
public class AgreementItem {

  private final long id;
  private final long tenantId;
  private final long agreementId;
  private final long resourceUnitId;
  private final long offeringId;
  private final Instant startTime;
  private final Instant endTime;
  private final BigDecimal unitPrice;
  private final BigDecimal quantity;
  private final BigDecimal discountAmount;
  private final BigDecimal amount;
  private final Instant effectiveFrom;
  private Instant effectiveTo;
  private String status;
  private final BigDecimal chargeableAreaSnapshot;
  private final String propertyFeeRate;
  private final String propertyFeePeriod;
  private final String utilityMeterRefs;
  private final String utilityTariffPolicyId;
  private final String parkingProfileSnapshot;

  private AgreementItem(
      long id, long tenantId, long agreementId, long resourceUnitId, long offeringId,
      Instant startTime, Instant endTime, BigDecimal unitPrice, BigDecimal quantity,
      BigDecimal discountAmount, BigDecimal amount, Instant effectiveFrom, Instant effectiveTo,
      String status, BigDecimal chargeableAreaSnapshot, String propertyFeeRate,
      String propertyFeePeriod, String utilityMeterRefs, String utilityTariffPolicyId,
      String parkingProfileSnapshot) {
    this.id = id;
    this.tenantId = tenantId;
    this.agreementId = agreementId;
    this.resourceUnitId = resourceUnitId;
    this.offeringId = offeringId;
    this.startTime = startTime;
    this.endTime = endTime;
    this.unitPrice = unitPrice;
    this.quantity = quantity;
    this.discountAmount = discountAmount;
    this.amount = amount;
    this.effectiveFrom = effectiveFrom;
    this.effectiveTo = effectiveTo;
    this.status = status;
    this.chargeableAreaSnapshot = chargeableAreaSnapshot;
    this.propertyFeeRate = propertyFeeRate;
    this.propertyFeePeriod = propertyFeePeriod;
    this.utilityMeterRefs = utilityMeterRefs;
    this.utilityTariffPolicyId = utilityTariffPolicyId;
    this.parkingProfileSnapshot = parkingProfileSnapshot;
  }

  public static AgreementItem create(
      long id, long tenantId, long agreementId, long resourceUnitId, long offeringId,
      Instant startTime, Instant endTime, BigDecimal unitPrice, BigDecimal quantity,
      BigDecimal discountAmount, Instant effectiveFrom, BigDecimal chargeableAreaSnapshot,
      String propertyFeeRate, String propertyFeePeriod, String utilityMeterRefs,
      String utilityTariffPolicyId, String parkingProfileSnapshot) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0 || resourceUnitId <= 0 || offeringId <= 0) {
      throw new IllegalArgumentException("Agreement item identifiers must be positive");
    }
    new AgreementPeriod(startTime, endTime);
    Objects.requireNonNull(effectiveFrom, "effectiveFrom must not be null");
    Objects.requireNonNull(unitPrice, "unitPrice must not be null");
    if (unitPrice.signum() < 0) {
      throw new IllegalArgumentException("unitPrice must not be negative");
    }
    BigDecimal qty = quantity == null ? BigDecimal.ONE : quantity;
    if (qty.signum() <= 0) {
      throw new IllegalArgumentException("quantity must be positive");
    }
    BigDecimal discount = discountAmount == null ? BigDecimal.ZERO : discountAmount;
    if (discount.signum() < 0) {
      throw new IllegalArgumentException("discountAmount must not be negative");
    }
    BigDecimal gross = unitPrice.multiply(qty).setScale(2, RoundingMode.HALF_UP);
    BigDecimal net = gross.subtract(discount).setScale(2, RoundingMode.HALF_UP);
    if (net.signum() < 0) {
      throw new IllegalArgumentException("item amount must not be negative");
    }
    return new AgreementItem(
        id, tenantId, agreementId, resourceUnitId, offeringId, startTime, endTime, unitPrice, qty,
        discount.setScale(2, RoundingMode.HALF_UP), net, effectiveFrom, null, "ACTIVE",
        chargeableAreaSnapshot, propertyFeeRate, propertyFeePeriod, utilityMeterRefs,
        utilityTariffPolicyId, parkingProfileSnapshot);
  }

  public static AgreementItem rehydrate(
      long id, long tenantId, long agreementId, long resourceUnitId, long offeringId,
      Instant startTime, Instant endTime, BigDecimal unitPrice, BigDecimal quantity,
      BigDecimal discountAmount, BigDecimal amount, Instant effectiveFrom, Instant effectiveTo,
      String status, BigDecimal chargeableAreaSnapshot, String propertyFeeRate,
      String propertyFeePeriod, String utilityMeterRefs, String utilityTariffPolicyId,
      String parkingProfileSnapshot) {
    return new AgreementItem(
        id, tenantId, agreementId, resourceUnitId, offeringId, startTime, endTime, unitPrice,
        quantity, discountAmount, amount, effectiveFrom, effectiveTo, status,
        chargeableAreaSnapshot, propertyFeeRate, propertyFeePeriod, utilityMeterRefs,
        utilityTariffPolicyId, parkingProfileSnapshot);
  }

  /** Ends the effective row instead of deleting it; history stays queryable. */
  public void endEffect(Instant when) {
    Objects.requireNonNull(when, "when must not be null");
    if (effectiveTo != null && !when.isAfter(effectiveFrom)) {
      throw new IllegalStateException("effectiveTo must be after effectiveFrom");
    }
    this.effectiveTo = when;
    this.status = "ENDED";
  }

  public boolean effectiveAt(Instant instant) {
    return instant != null && !instant.isBefore(effectiveFrom)
        && (effectiveTo == null || instant.isBefore(effectiveTo)) && "ACTIVE".equals(status);
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long agreementId() { return agreementId; }
  public long resourceUnitId() { return resourceUnitId; }
  public long offeringId() { return offeringId; }
  public Instant startTime() { return startTime; }
  public Instant endTime() { return endTime; }
  public BigDecimal unitPrice() { return unitPrice; }
  public BigDecimal quantity() { return quantity; }
  public BigDecimal discountAmount() { return discountAmount; }
  public BigDecimal amount() { return amount; }
  public Instant effectiveFrom() { return effectiveFrom; }
  public Instant effectiveTo() { return effectiveTo; }
  public String status() { return status; }
  public BigDecimal chargeableAreaSnapshot() { return chargeableAreaSnapshot; }
  public String propertyFeeRate() { return propertyFeeRate; }
  public String propertyFeePeriod() { return propertyFeePeriod; }
  public String utilityMeterRefs() { return utilityMeterRefs; }
  public String utilityTariffPolicyId() { return utilityTariffPolicyId; }
  public String parkingProfileSnapshot() { return parkingProfileSnapshot; }
}
