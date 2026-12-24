package com.company.alop.tax.domain.specification;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.domain.model.TaxErrors;
import com.company.alop.tax.domain.taxrule.TaxRule;
import java.time.Instant;
import java.util.Collection;
import java.util.Objects;

/**
 * Half-open interval overlap check for INV-TAX-1:
 * {@code existing.effectiveFrom < new.effectiveUntil AND existing.effectiveUntil > new.effectiveFrom}.
 * Rules in different {@code tenantId} scopes (e.g. platform vs concrete tenant) never overlap (INV-TAX-6).
 */
public final class TaxRuleOverlapSpecification {

  private TaxRuleOverlapSpecification() {
  }

  public static boolean intervalsOverlap(
      Instant startA, Instant endA, Instant startB, Instant endB) {
    Objects.requireNonNull(startA, "startA must not be null");
    Objects.requireNonNull(startB, "startB must not be null");
    return isBefore(startA, endB) && isBefore(startB, endA);
  }

  public static boolean overlapsActive(TaxRule candidate, Collection<TaxRule> existingRules) {
    Objects.requireNonNull(candidate, "candidate must not be null");
    Objects.requireNonNull(existingRules, "existingRules must not be null");
    for (TaxRule existing : existingRules) {
      if (existing == null || existing.id() == candidate.id()) {
        continue;
      }
      if (existing.status() == TaxRuleStatus.ACTIVE && existing.overlaps(candidate)) {
        return true;
      }
    }
    return false;
  }

  public static void requireNoActiveOverlap(TaxRule candidate, Collection<TaxRule> existingRules) {
    if (overlapsActive(candidate, existingRules)) {
      throw new BusinessException(TaxErrors.INTERVAL_OVERLAP);
    }
  }

  private static boolean isBefore(Instant left, Instant right) {
    return right == null || left.isBefore(right);
  }
}
