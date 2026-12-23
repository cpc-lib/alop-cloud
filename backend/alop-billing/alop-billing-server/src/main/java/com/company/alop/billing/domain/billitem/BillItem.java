package com.company.alop.billing.domain.billitem;

import com.company.alop.billing.api.enums.ChargeType;
import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

public final class BillItem {
  private static final int MONEY_SCALE = 2;

  private final long id;
  private final long tenantId;
  private final ChargeType chargeType;
  private final String description;
  private final BigDecimal quantity;
  private final BigDecimal unitPrice;
  private final BigDecimal originalAmount;
  private final BigDecimal discountAmount;
  private final BigDecimal finalAmount;
  private final long sourceRuleId;
  private final String calculationTrace;

  public BillItem(long id, long tenantId, ChargeType chargeType, String description,
      BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountAmount,
      long sourceRuleId, String calculationTrace) {
    if (id <= 0 || tenantId <= 0 || chargeType == null || quantity == null || quantity.signum() < 0
        || unitPrice == null || unitPrice.signum() < 0 || sourceRuleId < 0
        || calculationTrace == null || calculationTrace.isBlank()) {
      throw new BillingDomainException("BILL_ITEM_INVALID", "Bill item fields are invalid");
    }
    BigDecimal discount = discountAmount == null ? BigDecimal.ZERO : discountAmount;
    BigDecimal original = quantity.multiply(unitPrice).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    if (discount.signum() < 0 || discount.compareTo(original) > 0) {
      throw new BillingDomainException("BILL_ITEM_DISCOUNT_INVALID", "Discount exceeds original amount");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.chargeType = chargeType;
    this.description = description;
    this.quantity = quantity;
    this.unitPrice = unitPrice;
    this.originalAmount = original;
    this.discountAmount = discount.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    this.finalAmount = original.subtract(this.discountAmount).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    this.sourceRuleId = sourceRuleId;
    this.calculationTrace = calculationTrace;
  }

  public BillItem(long id, long tenantId, String chargeType, String description,
      BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountAmount,
      long sourceRuleId, String calculationTrace) {
    this(id, tenantId, parseChargeType(chargeType), description, quantity, unitPrice,
        discountAmount, sourceRuleId, calculationTrace);
  }

  private static ChargeType parseChargeType(String value) {
    try {
      return ChargeType.valueOf(Objects.requireNonNull(value, "chargeType").trim().toUpperCase());
    } catch (IllegalArgumentException ex) {
      throw new BillingDomainException("BILL_ITEM_CHARGE_TYPE_INVALID", "Unknown bill item charge type");
    }
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public ChargeType chargeType() { return chargeType; }
  public String description() { return description; }
  public BigDecimal quantity() { return quantity; }
  public BigDecimal unitPrice() { return unitPrice; }
  public BigDecimal originalAmount() { return originalAmount; }
  public BigDecimal discountAmount() { return discountAmount; }
  public BigDecimal finalAmount() { return finalAmount; }
  public long sourceRuleId() { return sourceRuleId; }
  public String calculationTrace() { return calculationTrace; }
}
