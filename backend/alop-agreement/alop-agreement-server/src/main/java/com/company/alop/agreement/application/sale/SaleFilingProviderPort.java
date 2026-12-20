package com.company.alop.agreement.application.sale;

/**
 * Anticorruption port for external government online-filing ({@code 网签备案}) providers.
 * Sandbox/unconfigured implementations must return {@code UNKNOWN} rather than fabricating {@code FILED}.
 */
@FunctionalInterface
public interface SaleFilingProviderPort {

  record FilingQueryOutcome(String status, String govFilingNo, String detail) {
    public static FilingQueryOutcome unknown() {
      return new FilingQueryOutcome("UNKNOWN", null, "No filing provider adapter configured");
    }
  }

  FilingQueryOutcome queryFilingStatus(long tenantId, String filingRequestNo);

  static SaleFilingProviderPort unknownOnly() {
    return (tenantId, reqNo) -> FilingQueryOutcome.unknown();
  }
}
