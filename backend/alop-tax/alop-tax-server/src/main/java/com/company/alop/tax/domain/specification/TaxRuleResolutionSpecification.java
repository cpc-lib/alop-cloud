package com.company.alop.tax.domain.specification;

import com.company.alop.tax.domain.policy.TaxScopePolicy;
import com.company.alop.tax.domain.taxrule.TaxRule;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;

/**
 * Resolves the authoritative ACTIVE rule for {@code (tenantId, jurisdictionCode, taxCategoryCode, businessTime)}:
 * concrete tenant rule takes precedence over platform fallback ({@code tenantId = 0}) per INV-TAX-6.
 */
public final class TaxRuleResolutionSpecification {

  private TaxRuleResolutionSpecification() {
  }

  public static Optional<TaxRule> resolveEffective(
      Collection<TaxRule> candidates,
      long tenantId,
      String jurisdictionCode,
      String taxCategoryCode,
      Instant businessTime) {
    Objects.requireNonNull(candidates, "candidates must not be null");
    Objects.requireNonNull(jurisdictionCode, "jurisdictionCode must not be null");
    Objects.requireNonNull(taxCategoryCode, "taxCategoryCode must not be null");
    Objects.requireNonNull(businessTime, "businessTime must not be null");

    String cleanJurisdiction = jurisdictionCode.trim();
    String cleanCategory = taxCategoryCode.trim();

    Optional<TaxRule> tenantMatch = candidates.stream()
        .filter(rule -> rule.tenantId() == tenantId)
        .filter(rule -> rule.jurisdictionCode().equals(cleanJurisdiction))
        .filter(rule -> rule.taxCategoryCode().equals(cleanCategory))
        .filter(rule -> rule.isEffectiveAt(businessTime))
        .max(Comparator.comparingInt(TaxRule::versionNo));

    if (tenantMatch.isPresent() || TaxScopePolicy.isPlatformScope(tenantId)) {
      return tenantMatch;
    }

    return candidates.stream()
        .filter(rule -> TaxScopePolicy.isPlatformScope(rule.tenantId()))
        .filter(rule -> rule.jurisdictionCode().equals(cleanJurisdiction))
        .filter(rule -> rule.taxCategoryCode().equals(cleanCategory))
        .filter(rule -> rule.isEffectiveAt(businessTime))
        .max(Comparator.comparingInt(TaxRule::versionNo));
  }
}
