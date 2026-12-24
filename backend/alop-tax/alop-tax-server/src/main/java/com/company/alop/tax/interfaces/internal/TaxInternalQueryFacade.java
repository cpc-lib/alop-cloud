package com.company.alop.tax.interfaces.internal;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tax.api.dto.CalculateTaxRequest;
import com.company.alop.tax.api.dto.TaxCalculationResultDto;
import com.company.alop.tax.api.dto.TaxRuleDto;
import com.company.alop.tax.application.query.TaxQueries;
import com.company.alop.tax.application.query.TaxQueryHandler;
import com.company.alop.tax.domain.model.TaxErrors;
import com.company.alop.tax.infrastructure.integration.TaxMetricsRecorder;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Internal query facade combining {@link TaxQueryHandler} with {@link TaxMetricsRecorder}.
 */
public class TaxInternalQueryFacade {

  private final TaxQueryHandler queryHandler;
  private final TaxMetricsRecorder metricsRecorder;

  public TaxInternalQueryFacade(TaxQueryHandler queryHandler, TaxMetricsRecorder metricsRecorder) {
    this.queryHandler = Objects.requireNonNull(queryHandler, "queryHandler must not be null");
    this.metricsRecorder = metricsRecorder;
  }

  public TaxCalculationResultDto calculate(CalculateTaxRequest request) {
    Objects.requireNonNull(request, "request must not be null");
    long startNanos = System.nanoTime();
    try {
      TaxCalculationResultDto result = queryHandler.handle(new TaxQueries.CalculateTaxQuery(
          request.tenantId(),
          request.jurisdictionCode(),
          request.taxCategoryCode(),
          request.businessTime(),
          request.amount(),
          request.currency(),
          request.amountMode()));
      if (metricsRecorder != null) {
        metricsRecorder.recordCalculation(
            result.taxModeSnapshot(), Duration.ofNanos(System.nanoTime() - startNanos));
      }
      return result;
    } catch (BusinessException ex) {
      if (metricsRecorder != null && TaxErrors.RULE_NOT_EFFECTIVE.code().equals(ex.error().code())) {
        metricsRecorder.recordNotEffective();
      }
      throw ex;
    }
  }

  public Optional<TaxRuleDto> resolveRule(
      long tenantId, String jurisdictionCode, String taxCategoryCode, Instant businessTime) {
    if (tenantId < 0) {
      throw new IllegalArgumentException("tenantId must be non-negative");
    }
    return queryHandler.handle(new TaxQueries.ResolveTaxRuleQuery(
        tenantId, jurisdictionCode, taxCategoryCode, businessTime));
  }
}
