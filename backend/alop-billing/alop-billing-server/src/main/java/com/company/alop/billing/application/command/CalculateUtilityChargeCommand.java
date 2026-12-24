package com.company.alop.billing.application.command;

import java.math.BigDecimal;
import java.util.Map;

public record CalculateUtilityChargeCommand(
    long tenantId,
    long usagePeriodId,
    long tariffPlanId,
    Map<String, BigDecimal> timeOfUseBuckets) {
  public CalculateUtilityChargeCommand {
    if (tenantId <= 0 || usagePeriodId <= 0 || tariffPlanId <= 0) {
      throw new IllegalArgumentException("Invalid CalculateUtilityChargeCommand");
    }
    timeOfUseBuckets = timeOfUseBuckets == null ? Map.of() : Map.copyOf(timeOfUseBuckets);
  }
}
