package com.company.alop.billing.domain.service;

import com.company.alop.billing.api.enums.ChargeType;
import com.company.alop.billing.domain.bill.Bill;
import com.company.alop.billing.domain.billitem.BillItem;
import com.company.alop.billing.domain.billingrule.BillingRule;
import com.company.alop.billing.domain.model.BillingDomainException;
import com.company.alop.billing.domain.policy.ParkingRentPolicy;
import com.company.alop.billing.domain.policy.PropertyFeePolicy;
import com.company.alop.billing.domain.policy.UtilityChargePolicy;
import com.company.alop.billing.domain.tariff.UtilityTariffPlan;
import com.company.alop.billing.domain.utility.UtilityUsagePeriod;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * Pure domain service orchestrating traceable {@link BillItem} construction across
 * utility, property management fee, and parking rent charge policies.
 */
public final class BillingDomainService {

  public BillItem createUtilityBillItem(
      long itemId,
      long tenantId,
      long sourceRuleId,
      UtilityUsagePeriod usagePeriod,
      UtilityTariffPlan tariffPlan,
      Map<String, BigDecimal> timeOfUseBuckets) {
    if (usagePeriod.tenantId() != tenantId || tariffPlan.tenantId() != tenantId) {
      throw new BillingDomainException("BILLING_TENANT_MISMATCH", "Cross-tenant utility billing is forbidden");
    }
    UtilityChargePolicy.Result result = UtilityChargePolicy.calculate(usagePeriod, tariffPlan, timeOfUseBuckets);
    ChargeType chargeType = resolveUtilityChargeType(usagePeriod.utilityType());
    return new BillItem(
        itemId,
        tenantId,
        chargeType,
        usagePeriod.utilityType() + " usage (" + usagePeriod.periodStart() + " ~ " + usagePeriod.periodEnd() + ")",
        BigDecimal.ONE,
        result.amount(),
        BigDecimal.ZERO,
        sourceRuleId,
        result.trace().toJson());
  }

  public BillItem createPropertyFeeBillItem(
      long itemId,
      BillingRule rule,
      LocalDate periodStart,
      LocalDate periodEnd) {
    if (rule == null || rule.chargeType() != ChargeType.PROPERTY_MANAGEMENT_FEE) {
      throw new BillingDomainException("PROPERTY_FEE_RULE_INVALID", "A property management fee rule is required");
    }
    PropertyFeePolicy.Result result = PropertyFeePolicy.calculate(
        rule.calculationType(),
        rule.chargeableAreaSnapshot(),
        rule.unitPrice(),
        rule.periodicAmount(),
        rule.periodicAmount(),
        null,
        rule.rateVersion(),
        periodStart,
        periodEnd);
    return new BillItem(
        itemId,
        rule.tenantId(),
        ChargeType.PROPERTY_MANAGEMENT_FEE,
        "Property management fee (" + periodStart + " ~ " + periodEnd + ")",
        BigDecimal.ONE,
        result.amount(),
        BigDecimal.ZERO,
        rule.id(),
        result.trace().toJson());
  }

  public BillItem createParkingRentBillItem(
      long itemId,
      long tenantId,
      long sourceRuleId,
      long parkingSpaceId,
      ParkingRentPolicy.BindingMode bindingMode,
      BigDecimal monthlyRent,
      LocalDate periodStart,
      LocalDate periodEnd) {
    ParkingRentPolicy.Result result = ParkingRentPolicy.calculate(
        parkingSpaceId, bindingMode, monthlyRent, periodStart, periodEnd);
    return new BillItem(
        itemId,
        tenantId,
        ChargeType.PARKING_RENT,
        "Parking rent #" + parkingSpaceId + " (" + bindingMode.name() + ")",
        BigDecimal.ONE,
        result.amount(),
        BigDecimal.ZERO,
        sourceRuleId,
        result.trace().toJson());
  }

  public void issueBill(Bill bill) {
    if (bill == null) {
      throw new BillingDomainException("BILL_REQUIRED", "Bill is required");
    }
    bill.issue();
  }

  private static ChargeType resolveUtilityChargeType(String utilityType) {
    if (utilityType == null) {
      throw new BillingDomainException("UTILITY_TYPE_REQUIRED", "Utility type is required");
    }
    return switch (utilityType.trim().toUpperCase()) {
      case "WATER" -> ChargeType.WATER;
      case "ELECTRICITY" -> ChargeType.ELECTRICITY;
      case "EV_CHARGING", "EV_CHARGING_ELECTRICITY" -> ChargeType.EV_CHARGING_ELECTRICITY;
      default -> throw new BillingDomainException("UTILITY_TYPE_UNSUPPORTED", "Unsupported utility type: " + utilityType);
    };
  }
}
