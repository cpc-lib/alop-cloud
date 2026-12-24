package com.company.alop.billing.domain.policy;

import com.company.alop.billing.domain.calculator.TariffCalculator;
import com.company.alop.billing.domain.model.BillingDomainException;
import com.company.alop.billing.domain.tariff.UtilityTariffPlan;
import com.company.alop.billing.domain.utility.UtilityUsagePeriod;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * Policy ensuring WATER/ELECTRICITY charges strictly consume a verified {@link UtilityUsagePeriod}
 * and its snapshotted {@link UtilityTariffPlan} version under the same tenant.
 */
public final class UtilityChargePolicy {

  public record Result(
      BigDecimal billableUsage,
      BigDecimal amount,
      long meterId,
      long readingId,
      long tariffPlanId,
      int tariffVersion,
      CalculationTrace trace) {}

  private UtilityChargePolicy() {}

  public static Result calculate(
      UtilityUsagePeriod usagePeriod,
      UtilityTariffPlan tariffPlan,
      Map<String, BigDecimal> timeOfUseBuckets) {
    if (usagePeriod == null || tariffPlan == null) {
      throw new BillingDomainException("UTILITY_POLICY_INPUT_REQUIRED", "Usage period and tariff plan are required");
    }
    if (usagePeriod.tenantId() != tariffPlan.tenantId()) {
      throw new BillingDomainException("UTILITY_TENANT_MISMATCH", "Usage period and tariff plan tenant mismatch");
    }
    if (!usagePeriod.isBillable()) {
      throw new BillingDomainException(
          "UTILITY_USAGE_NOT_VERIFIED", "Only verified utility usage periods can be billed");
    }
    if (usagePeriod.tariffPlanId() != tariffPlan.id()
        || usagePeriod.tariffVersion() != tariffPlan.versionNo()) {
      throw new BillingDomainException(
          "UTILITY_TARIFF_VERSION_MISMATCH", "Tariff plan version does not match usage snapshot");
    }
    BigDecimal amount = timeOfUseBuckets != null && !timeOfUseBuckets.isEmpty()
        ? TariffCalculator.calculateTimeOfUse(tariffPlan, timeOfUseBuckets)
        : TariffCalculator.calculate(tariffPlan, usagePeriod.billableUsage());
    BigDecimal rounded = amount.setScale(2, RoundingMode.HALF_UP);
    CalculationTrace trace = CalculationTrace.builder("UTILITY_CHARGE_POLICY")
        .attribute("usagePeriodId", usagePeriod.id())
        .attribute("meterId", usagePeriod.meterId())
        .attribute("startReadingId", usagePeriod.startReadingId())
        .attribute("endReadingId", usagePeriod.endReadingId())
        .attribute("utilityType", usagePeriod.utilityType())
        .attribute("billableUsage", usagePeriod.billableUsage().toPlainString())
        .attribute("tariffPlanId", tariffPlan.id())
        .attribute("tariffVersion", tariffPlan.versionNo())
        .attribute("pricingMode", tariffPlan.pricingMode().name())
        .step(ChargeCalculationOrder.BASE, usagePeriod.billableUsage(), amount, "tariff=" + tariffPlan.tariffCode())
        .step(ChargeCalculationOrder.ROUNDING, amount, rounded, "HALF_UP scale=2")
        .build();
    return new Result(
        usagePeriod.billableUsage(),
        rounded,
        usagePeriod.meterId(),
        usagePeriod.endReadingId(),
        tariffPlan.id(),
        tariffPlan.versionNo(),
        trace);
  }
}
