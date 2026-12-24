package com.company.alop.tax.infrastructure.integration;

import com.company.alop.tax.domain.taxrule.TaxRule;
import java.util.Objects;

/**
 * Formats immutable, PII-free JSON snapshots for tax audit logs.
 */
public final class TaxCalculationAuditAdapter {

  private TaxCalculationAuditAdapter() {
  }

  public static String toRuleAuditJson(TaxRule rule) {
    Objects.requireNonNull(rule, "rule must not be null");
    return "{\"id\":" + rule.id()
        + ",\"tenantId\":" + rule.tenantId()
        + ",\"jurisdictionCode\":\"" + esc(rule.jurisdictionCode())
        + "\",\"taxCategoryCode\":\"" + esc(rule.taxCategoryCode())
        + "\",\"taxMode\":\"" + rule.taxMode().name()
        + "\",\"taxRate\":\"" + rule.taxRate().toPlainString()
        + "\",\"versionNo\":" + rule.versionNo()
        + ",\"status\":\"" + rule.status().name() + "\"}";
  }

  private static String esc(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
