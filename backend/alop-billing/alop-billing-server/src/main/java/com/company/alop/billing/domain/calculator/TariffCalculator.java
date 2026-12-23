package com.company.alop.billing.domain.calculator;

import com.company.alop.billing.domain.tariff.UtilityTariffPlan;
import java.math.BigDecimal;
import java.util.Map;

public final class TariffCalculator {
  private TariffCalculator() {}

  public static BigDecimal calculate(UtilityTariffPlan plan, BigDecimal usage) {
    return plan.calculate(usage);
  }

  public static BigDecimal calculateTimeOfUse(UtilityTariffPlan plan, Map<String, BigDecimal> usageByBucket) {
    return plan.calculateTimeOfUse(usageByBucket);
  }
}
