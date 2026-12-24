package com.company.alop.billing.application.query;

import java.time.LocalDate;

public record PreviewPropertyManagementFeeQuery(
    long tenantId,
    long agreementId,
    long ruleId,
    LocalDate periodStart,
    LocalDate periodEnd) {
  public PreviewPropertyManagementFeeQuery {
    if (tenantId <= 0 || agreementId <= 0 || ruleId <= 0
        || periodStart == null || periodEnd == null || periodEnd.isBefore(periodStart)) {
      throw new IllegalArgumentException("Invalid PreviewPropertyManagementFeeQuery");
    }
  }
}
