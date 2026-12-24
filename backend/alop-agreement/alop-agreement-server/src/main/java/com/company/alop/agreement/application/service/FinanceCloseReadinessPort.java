package com.company.alop.agreement.application.service;

import java.util.List;

/**
 * Gate port queried by AgreementLifecycleService before transitioning an Agreement to CLOSED.
 */
public interface FinanceCloseReadinessPort {

  record CloseReadinessResult(boolean ready, List<String> blockers) {
    public static CloseReadinessResult readyResult() {
      return new CloseReadinessResult(true, List.of());
    }
  }

  CloseReadinessResult checkCloseReadiness(long tenantId, long agreementId);
}
