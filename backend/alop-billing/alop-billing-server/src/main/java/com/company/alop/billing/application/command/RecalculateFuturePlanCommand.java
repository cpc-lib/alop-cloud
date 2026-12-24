package com.company.alop.billing.application.command;

import java.time.LocalDate;

public record RecalculateFuturePlanCommand(
    long tenantId,
    long agreementId,
    int newPlanVersion,
    LocalDate effectiveFromDate,
    String reason) {
  public RecalculateFuturePlanCommand {
    if (tenantId <= 0 || agreementId <= 0 || newPlanVersion <= 0
        || effectiveFromDate == null || reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("Invalid RecalculateFuturePlanCommand");
    }
  }
}
