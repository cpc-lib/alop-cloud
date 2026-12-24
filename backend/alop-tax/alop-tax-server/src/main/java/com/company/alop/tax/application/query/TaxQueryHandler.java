package com.company.alop.tax.application.query;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tax.api.dto.TaxCalculationResultDto;
import com.company.alop.tax.api.dto.TaxCategoryDto;
import com.company.alop.tax.api.dto.TaxRuleDto;
import com.company.alop.tax.application.assembler.TaxDtoAssembler;
import com.company.alop.tax.domain.model.TaxErrors;
import com.company.alop.tax.domain.policy.TaxScopePolicy;
import com.company.alop.tax.domain.repository.TaxCategoryRepository;
import com.company.alop.tax.domain.repository.TaxRuleRepository;
import com.company.alop.tax.domain.service.TaxCalculation;
import com.company.alop.tax.domain.service.TaxCalculator;
import com.company.alop.tax.domain.taxrule.TaxRule;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure read-side query handler for tax rules, categories, and deterministic calculations.
 */
public class TaxQueryHandler {

  private final TaxRuleRepository ruleRepository;
  private final TaxCategoryRepository categoryRepository;

  public TaxQueryHandler(TaxRuleRepository ruleRepository, TaxCategoryRepository categoryRepository) {
    this.ruleRepository = Objects.requireNonNull(ruleRepository, "ruleRepository must not be null");
    this.categoryRepository = Objects.requireNonNull(categoryRepository, "categoryRepository must not be null");
  }

  public List<TaxRuleDto> handle(TaxQueries.ListTaxRulesQuery query) {
    Objects.requireNonNull(query, "query must not be null");
    TaxScopePolicy.requireViewAccess(query.actorTenantId(), query.platformAdmin(), query.targetTenantId());
    return ruleRepository.listByTenant(query.targetTenantId(), query.taxCategoryCode(), query.status()).stream()
        .map(TaxDtoAssembler::toDto)
        .toList();
  }

  public Optional<TaxRuleDto> handle(TaxQueries.GetTaxRuleQuery query) {
    Objects.requireNonNull(query, "query must not be null");
    TaxScopePolicy.requireViewAccess(query.actorTenantId(), query.platformAdmin(), query.targetTenantId());
    return ruleRepository.findById(query.targetTenantId(), query.ruleId())
        .map(TaxDtoAssembler::toDto);
  }

  public Optional<TaxRuleDto> handle(TaxQueries.ResolveTaxRuleQuery query) {
    Objects.requireNonNull(query, "query must not be null");
    return ruleRepository.findEffectiveWithFallback(
        query.tenantId(),
        query.jurisdictionCode().trim(),
        query.taxCategoryCode().trim(),
        query.businessTime())
        .map(TaxDtoAssembler::toDto);
  }

  public TaxCalculationResultDto handle(TaxQueries.CalculateTaxQuery query) {
    Objects.requireNonNull(query, "query must not be null");
    TaxRule rule = ruleRepository.findEffectiveWithFallback(
        query.tenantId(),
        query.jurisdictionCode().trim(),
        query.taxCategoryCode().trim(),
        query.businessTime())
        .orElseThrow(() -> new BusinessException(TaxErrors.RULE_NOT_EFFECTIVE));
    TaxCalculation calculation = TaxCalculator.calculate(
        rule, query.amount(), query.currency(), query.amountMode());
    return TaxDtoAssembler.toResultDto(rule, calculation);
  }

  public List<TaxCategoryDto> handle(TaxQueries.ListTaxCategoriesQuery query) {
    Objects.requireNonNull(query, "query must not be null");
    return categoryRepository.listVisibleToTenant(query.tenantId()).stream()
        .map(TaxDtoAssembler::toDto)
        .toList();
  }

  public Optional<TaxCategoryDto> findCategory(long tenantId, String categoryCode) {
    Objects.requireNonNull(categoryCode, "categoryCode must not be null");
    return categoryRepository.findByCode(tenantId, categoryCode.trim())
        .map(TaxDtoAssembler::toDto);
  }
}
