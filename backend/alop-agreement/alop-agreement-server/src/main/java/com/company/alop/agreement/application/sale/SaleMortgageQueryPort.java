package com.company.alop.agreement.application.sale;

import java.math.BigDecimal;

/**
 * Anticorruption port for bank mortgage escrow disbursement verification.
 * Unconfigured adapters must return {@code UNKNOWN} rather than fabricating {@code DISBURSED}.
 */
@FunctionalInterface
public interface SaleMortgageQueryPort {

  record MortgageQueryOutcome(String status, BigDecimal disbursedAmount, String bankRef) {
    public static MortgageQueryOutcome unknown() {
      return new MortgageQueryOutcome("UNKNOWN", BigDecimal.ZERO, null);
    }
  }

  MortgageQueryOutcome queryDisbursement(long tenantId, String mortgageNo, String providerRef);

  static SaleMortgageQueryPort unknownOnly() {
    return (tenantId, no, ref) -> MortgageQueryOutcome.unknown();
  }
}
