package com.company.alop.tax.domain.repository;

import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.domain.taxrule.TaxRule;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Domain repository port for {@link TaxRule} aggregates.
 */
public interface TaxRuleRepository {

  Optional<TaxRule> findById(long tenantId, long ruleId);

  List<TaxRule> findActiveForScope(long tenantId, String jurisdictionCode, String taxCategoryCode);

  Optional<TaxRule> findEffectiveWithFallback(
      long tenantId, String jurisdictionCode, String taxCategoryCode, Instant businessTime);

  List<TaxRule> listByTenant(long tenantId, String taxCategoryCode, TaxRuleStatus status);

  int nextVersionNo(long tenantId, String jurisdictionCode, String taxCategoryCode);

  void save(TaxRule rule);

  boolean updateStatusCas(
      long tenantId, long ruleId, int expectedVersionNo, TaxRuleStatus expectedStatus, TaxRuleStatus newStatus, Instant updatedAt);
}
