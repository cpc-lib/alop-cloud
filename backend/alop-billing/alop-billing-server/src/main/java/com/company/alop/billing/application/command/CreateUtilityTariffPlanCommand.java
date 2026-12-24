package com.company.alop.billing.application.command;

import com.company.alop.billing.api.enums.TariffPricingMode;
import com.company.alop.billing.api.enums.UtilityType;
import com.company.alop.billing.domain.tariff.TariffTier;
import java.time.Instant;
import java.util.List;

public record CreateUtilityTariffPlanCommand(
    long tenantId,
    String tariffCode,
    UtilityType utilityType,
    TariffPricingMode pricingMode,
    String currency,
    String unitCode,
    Instant effectiveFrom,
    Instant effectiveTo,
    List<TariffTier> tiers) {
  public CreateUtilityTariffPlanCommand {
    if (tenantId <= 0 || tariffCode == null || tariffCode.isBlank()
        || utilityType == null || pricingMode == null
        || currency == null || currency.trim().length() != 3
        || tiers == null || tiers.isEmpty()) {
      throw new IllegalArgumentException("Invalid CreateUtilityTariffPlanCommand");
    }
    tiers = List.copyOf(tiers);
  }
}
