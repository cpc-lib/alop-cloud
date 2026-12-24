package com.company.alop.billing.application.command;

import com.company.alop.billing.api.enums.CalculationType;
import java.math.BigDecimal;
import java.time.LocalDate;

public record CreatePropertyManagementFeeRuleCommand(
    long tenantId,
    long agreementId,
    CalculationType calculationType,
    int cycleMonths,
    BigDecimal chargeableAreaSnapshot,
    BigDecimal unitPrice,
    BigDecimal fixedAmount,
    LocalDate startDate,
    LocalDate endDate) {
  public CreatePropertyManagementFeeRuleCommand {
    if (tenantId <= 0 || agreementId <= 0 || calculationType == null
        || cycleMonths < 1 || cycleMonths > 12
        || startDate == null || endDate == null || endDate.isBefore(startDate)) {
      throw new IllegalArgumentException("Invalid CreatePropertyManagementFeeRuleCommand");
    }
  }
}
