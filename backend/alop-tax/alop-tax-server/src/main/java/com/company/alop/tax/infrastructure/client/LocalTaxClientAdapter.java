package com.company.alop.tax.infrastructure.client;

import com.company.alop.tax.api.client.TaxCategoryClient;
import com.company.alop.tax.api.client.TaxClient;
import com.company.alop.tax.api.dto.CalculateTaxRequest;
import com.company.alop.tax.api.dto.TaxCalculationResultDto;
import com.company.alop.tax.api.dto.TaxCategoryDto;
import com.company.alop.tax.api.dto.TaxRuleDto;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.application.query.TaxQueries;
import com.company.alop.tax.application.query.TaxQueryHandler;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * In-process adapter implementing {@link TaxClient} and {@link TaxCategoryClient} via {@link TaxQueryHandler}.
 */
public class LocalTaxClientAdapter implements TaxClient, TaxCategoryClient {

  private final TaxQueryHandler queryHandler;

  public LocalTaxClientAdapter(TaxQueryHandler queryHandler) {
    this.queryHandler = Objects.requireNonNull(queryHandler, "queryHandler must not be null");
  }

  @Override
  public TaxCalculationResultDto calculateTax(CalculateTaxRequest request) {
    Objects.requireNonNull(request, "request must not be null");
    return queryHandler.handle(new TaxQueries.CalculateTaxQuery(
        request.tenantId(),
        request.jurisdictionCode(),
        request.taxCategoryCode(),
        request.businessTime(),
        request.amount(),
        request.currency(),
        request.amountMode()));
  }

  @Override
  public Optional<TaxRuleDto> resolveEffectiveRule(
      long tenantId, String jurisdictionCode, String taxCategoryCode, Instant businessTime) {
    return queryHandler.handle(new TaxQueries.ResolveTaxRuleQuery(
        tenantId, jurisdictionCode, taxCategoryCode, businessTime));
  }

  @Override
  public List<TaxRuleDto> listRules(long tenantId, String taxCategoryCode, TaxRuleStatus status) {
    return queryHandler.handle(new TaxQueries.ListTaxRulesQuery(
        tenantId, tenantId == 0L, tenantId, taxCategoryCode, status));
  }

  @Override
  public List<TaxCategoryDto> listVisibleCategories(long tenantId) {
    return queryHandler.handle(new TaxQueries.ListTaxCategoriesQuery(tenantId));
  }

  @Override
  public Optional<TaxCategoryDto> findCategory(long tenantId, String categoryCode) {
    return queryHandler.findCategory(tenantId, categoryCode);
  }
}
