package com.company.alop.ap.application.service;

/**
 * Anticorruption port for external AP payout disbursement status reconciliation.
 * Unconfigured implementations must return {@code UNKNOWN} rather than fabricating {@code EXECUTED}.
 */
@FunctionalInterface
public interface ApPayoutQueryPort {

  record PayoutQueryOutcome(String status, String bankRef) {
    public static PayoutQueryOutcome unknown() {
      return new PayoutQueryOutcome("UNKNOWN", null);
    }
  }

  PayoutQueryOutcome queryPayout(long tenantId, String requestNo);

  static ApPayoutQueryPort unknownOnly() {
    return (tenantId, requestNo) -> PayoutQueryOutcome.unknown();
  }
}
