package com.company.alop.framework.audit;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;

/**
 * Compliance retention policy enforcing minimum immutable retention windows before
 * {@code audit_log} entries become eligible for cold archival (WORM object storage).
 */
public final class AuditRetentionPolicy {

  /** Financial, tax, contract, and presale records: 10-year minimum retention (3650 days). */
  public static final long FINANCIAL_CONTRACT_RETENTION_DAYS = 3650L;
  /** IAM, tenant lifecycle, support session, and signing-key records: 7-year minimum retention (2555 days). */
  public static final long SECURITY_IAM_RETENTION_DAYS = 2555L;
  /** Global floor preventing premature archive/export of recent immutable logs. */
  public static final long MIN_RETENTION_DAYS = SECURITY_IAM_RETENTION_DAYS;

  private static final Set<String> TEN_YEAR_TYPES = Set.of(
      "FINANCE_ALLOCATION", "SECURITY_DEPOSIT", "REFUND_ORDER", "INVOICE", "INVOICE_APP",
      "INVOICE_RED_APP", "AGREEMENT", "SALE_FILING", "SALE_AREA", "SALE_TRANSFER",
      "SALE_CANCEL", "SALE_COMMISSION", "SALE_PERMIT", "SALE_ESCROW", "SALE_SUBSCRIPTION", "SALE_CONTRACT");

  private AuditRetentionPolicy() {
  }

  public static long retentionDaysFor(String businessType) {
    if (businessType != null && TEN_YEAR_TYPES.contains(businessType.trim().toUpperCase())) {
      return FINANCIAL_CONTRACT_RETENTION_DAYS;
    }
    return SECURITY_IAM_RETENTION_DAYS;
  }

  public static boolean isEligibleForArchive(String businessType, Instant createdAt, Instant asOf) {
    if (createdAt == null || asOf == null) {
      return false;
    }
    long requiredDays = retentionDaysFor(businessType);
    return !createdAt.isAfter(asOf.minus(Duration.ofDays(requiredDays)));
  }
}
