package com.company.alop.billing.domain.billingrule;

import com.company.alop.billing.api.enums.CalculationType;
import com.company.alop.billing.api.enums.ChargeType;
import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * Versioned billing rule derived from an agreement.
 * Invariants:
 * - Long-lease cycleMonths must be between 1 and 12 inclusive.
 * - Published historical rules are immutable and cannot be overwritten in place.
 * - PROPERTY_MANAGEMENT_FEE preserves chargeableAreaSnapshot and rateVersion.
 */
public final class BillingRule {
  private static final int MIN_CYCLE_MONTHS = 1;
  private static final int MAX_CYCLE_MONTHS = 12;

  private final long id;
  private final long tenantId;
  private final long agreementId;
  private final ChargeType chargeType;
  private final CalculationType calculationType;
  private final int cycleMonths;
  private final BigDecimal unitPrice;
  private final BigDecimal quantity;
  private final BigDecimal chargeableAreaSnapshot;
  private final int rateVersion;
  private final LocalDate startDate;
  private final LocalDate endDate;
  private BillingRuleStatus status;
  private int version;

  public BillingRule(
      long id,
      long tenantId,
      long agreementId,
      ChargeType chargeType,
      CalculationType calculationType,
      int cycleMonths,
      BigDecimal unitPrice,
      BigDecimal quantity,
      BigDecimal chargeableAreaSnapshot,
      int rateVersion,
      LocalDate startDate,
      LocalDate endDate,
      BillingRuleStatus status,
      int version) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0 || chargeType == null || calculationType == null
        || startDate == null || endDate == null || endDate.isBefore(startDate)
        || unitPrice == null || unitPrice.signum() < 0
        || quantity == null || quantity.signum() < 0
        || rateVersion <= 0 || status == null || version < 0) {
      throw new BillingDomainException("BILLING_RULE_INVALID", "Billing rule fields are invalid");
    }
    if (cycleMonths < MIN_CYCLE_MONTHS || cycleMonths > MAX_CYCLE_MONTHS) {
      throw new BillingDomainException("BILLING_RULE_CYCLE_INVALID", "Billing cycle must be 1 to 12 months");
    }
    if (chargeType == ChargeType.PROPERTY_MANAGEMENT_FEE
        && calculationType == CalculationType.PER_AREA_PER_MONTH
        && (chargeableAreaSnapshot == null || chargeableAreaSnapshot.signum() <= 0)) {
      throw new BillingDomainException(
          "PROPERTY_FEE_AREA_SNAPSHOT_REQUIRED",
          "Property management fee requires positive chargeableAreaSnapshot");
    }
    if (chargeableAreaSnapshot != null && chargeableAreaSnapshot.signum() < 0) {
      throw new BillingDomainException("BILLING_RULE_AREA_INVALID", "Chargeable area snapshot cannot be negative");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.agreementId = agreementId;
    this.chargeType = chargeType;
    this.calculationType = calculationType;
    this.cycleMonths = cycleMonths;
    this.unitPrice = unitPrice;
    this.quantity = quantity;
    this.chargeableAreaSnapshot = chargeableAreaSnapshot;
    this.rateVersion = rateVersion;
    this.startDate = startDate;
    this.endDate = endDate;
    this.status = status;
    this.version = version;
  }

  public void publish() {
    if (status != BillingRuleStatus.DRAFT) {
      throw new BillingDomainException("BILLING_RULE_PUBLISH_INVALID_STATE", "Only draft rules can be published");
    }
    status = BillingRuleStatus.PUBLISHED;
    version++;
  }

  /**
   * Creates a successor rule version instead of mutating a published historical rule.
   */
  public BillingRule supersedeWith(
      long newRuleId,
      BigDecimal newUnitPrice,
      BigDecimal newQuantity,
      BigDecimal newChargeableAreaSnapshot,
      LocalDate newStartDate,
      LocalDate newEndDate) {
    if (status != BillingRuleStatus.PUBLISHED) {
      throw new BillingDomainException(
          "BILLING_RULE_SUPERSEDE_INVALID_STATE", "Only published rules can be superseded");
    }
    BillingRule next = new BillingRule(
        newRuleId,
        tenantId,
        agreementId,
        chargeType,
        calculationType,
        cycleMonths,
        newUnitPrice,
        newQuantity,
        newChargeableAreaSnapshot,
        rateVersion + 1,
        newStartDate,
        newEndDate,
        BillingRuleStatus.PUBLISHED,
        0);
    status = BillingRuleStatus.SUPERSEDED;
    version++;
    return next;
  }

  public void assertMutableDraft() {
    if (status == BillingRuleStatus.PUBLISHED || status == BillingRuleStatus.SUPERSEDED) {
      throw new BillingDomainException(
          "BILLING_RULE_HISTORICAL_IMMUTABLE", "Published historical billing rules cannot be overwritten");
    }
  }

  public void deactivate() {
    if (status == BillingRuleStatus.INACTIVE) {
      throw new BillingDomainException("BILLING_RULE_ALREADY_INACTIVE", "Billing rule is already inactive");
    }
    status = BillingRuleStatus.INACTIVE;
    version++;
  }

  public BigDecimal periodicAmount() {
    return unitPrice.multiply(quantity).setScale(2, RoundingMode.HALF_UP);
  }

  public boolean isActive() {
    return status == BillingRuleStatus.PUBLISHED;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long agreementId() { return agreementId; }
  public ChargeType chargeType() { return chargeType; }
  public CalculationType calculationType() { return calculationType; }
  public int cycleMonths() { return cycleMonths; }
  public BigDecimal unitPrice() { return unitPrice; }
  public BigDecimal quantity() { return quantity; }
  public BigDecimal chargeableAreaSnapshot() { return chargeableAreaSnapshot; }
  public int rateVersion() { return rateVersion; }
  public LocalDate startDate() { return startDate; }
  public LocalDate endDate() { return endDate; }
  public BillingRuleStatus status() { return status; }
  public int version() { return version; }
}
