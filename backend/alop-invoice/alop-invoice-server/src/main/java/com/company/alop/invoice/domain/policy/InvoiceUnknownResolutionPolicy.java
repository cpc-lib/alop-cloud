package com.company.alop.invoice.domain.policy;

import java.util.Locale;

/** Pure policy governing how provider query outcomes resolve {@code UNKNOWN} invoice/red-flush states. */
public final class InvoiceUnknownResolutionPolicy {

  public enum ResolutionDecision {
    KEEP_UNKNOWN,
    RESOLVE_SUCCEEDED,
    RESOLVE_FAILED,
    RESOLVE_REJECTED
  }

  private InvoiceUnknownResolutionPolicy() {}

  public static ResolutionDecision decideInvoiceIssue(String providerStatus, String invoiceNo) {
    if (providerStatus == null || providerStatus.isBlank()) {
      return ResolutionDecision.KEEP_UNKNOWN;
    }
    return switch (providerStatus.trim().toUpperCase(Locale.ROOT)) {
      case "ISSUED" -> (invoiceNo != null && !invoiceNo.isBlank())
          ? ResolutionDecision.RESOLVE_SUCCEEDED
          : ResolutionDecision.KEEP_UNKNOWN;
      case "FAILED" -> ResolutionDecision.RESOLVE_FAILED;
      case "REJECTED" -> ResolutionDecision.RESOLVE_REJECTED;
      default -> ResolutionDecision.KEEP_UNKNOWN;
    };
  }

  public static ResolutionDecision decideRedFlush(String providerStatus) {
    if (providerStatus == null || providerStatus.isBlank()) {
      return ResolutionDecision.KEEP_UNKNOWN;
    }
    return switch (providerStatus.trim().toUpperCase(Locale.ROOT)) {
      case "SUCCEEDED", "ISSUED", "RED_FLUSHED" -> ResolutionDecision.RESOLVE_SUCCEEDED;
      case "FAILED" -> ResolutionDecision.RESOLVE_FAILED;
      case "REJECTED" -> ResolutionDecision.RESOLVE_REJECTED;
      default -> ResolutionDecision.KEEP_UNKNOWN;
    };
  }
}
