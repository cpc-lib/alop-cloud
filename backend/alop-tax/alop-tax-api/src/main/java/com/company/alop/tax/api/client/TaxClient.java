package com.company.alop.tax.api.client;

import com.company.alop.tax.api.dto.CalculateTaxRequest;
import com.company.alop.tax.api.dto.TaxCalculationResultDto;
import com.company.alop.tax.api.dto.TaxRuleDto;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Published client contract for querying and calculating tax rules.
 */
public interface TaxClient {

  TaxCalculationResultDto calculateTax(CalculateTaxRequest request);

  Optional<TaxRuleDto> resolveEffectiveRule(
      long tenantId, String jurisdictionCode, String taxCategoryCode, Instant businessTime);

  List<TaxRuleDto> listRules(long tenantId, String taxCategoryCode, TaxRuleStatus status);
}
