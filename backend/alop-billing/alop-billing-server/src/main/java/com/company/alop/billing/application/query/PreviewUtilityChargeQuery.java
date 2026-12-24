package com.company.alop.billing.application.query;

public record PreviewUtilityChargeQuery(long tenantId, long usagePeriodId) {
  public PreviewUtilityChargeQuery {
    if (tenantId <= 0 || usagePeriodId <= 0) {
      throw new IllegalArgumentException("Invalid PreviewUtilityChargeQuery");
    }
  }
}
