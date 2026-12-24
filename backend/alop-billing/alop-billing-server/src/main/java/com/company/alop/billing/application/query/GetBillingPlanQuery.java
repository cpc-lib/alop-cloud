package com.company.alop.billing.application.query;

public record GetBillingPlanQuery(long tenantId, long agreementId, int planVersion) {
  public GetBillingPlanQuery {
    if (tenantId <= 0 || agreementId <= 0 || planVersion <= 0) {
      throw new IllegalArgumentException("Invalid GetBillingPlanQuery");
    }
  }
}
