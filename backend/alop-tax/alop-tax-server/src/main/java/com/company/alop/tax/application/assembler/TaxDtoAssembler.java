package com.company.alop.tax.application.assembler;

import com.company.alop.tax.api.dto.TaxCalculationResultDto;
import com.company.alop.tax.api.dto.TaxCategoryDto;
import com.company.alop.tax.api.dto.TaxRuleDto;
import com.company.alop.tax.api.dto.TaxSnapshotDto;
import com.company.alop.tax.api.enums.TaxMode;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.api.event.TaxEventType;
import com.company.alop.tax.api.event.TaxRulePublishedEventDto;
import com.company.alop.tax.application.service.TaxRuleService;
import com.company.alop.tax.domain.event.TaxRulePublishedDomainEvent;
import com.company.alop.tax.domain.service.TaxCalculation;
import com.company.alop.tax.domain.taxcategory.TaxCategory;
import com.company.alop.tax.domain.taxrule.TaxRule;
import com.company.alop.tax.domain.taxsnapshot.TaxSnapshot;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure assembler translating between tax domain objects and published API DTOs/events.
 */
public final class TaxDtoAssembler {

  private TaxDtoAssembler() {
  }

  public static TaxCategoryDto toDto(TaxCategory category) {
    Objects.requireNonNull(category, "category must not be null");
    return new TaxCategoryDto(
        category.id(),
        category.tenantId(),
        category.categoryCode(),
        category.categoryName(),
        category.active());
  }

  public static TaxRuleDto toDto(TaxRule rule) {
    Objects.requireNonNull(rule, "rule must not be null");
    return new TaxRuleDto(
        rule.id(),
        rule.tenantId(),
        rule.jurisdictionCode(),
        rule.taxCategoryCode(),
        rule.taxMode(),
        rule.taxRate(),
        rule.effectiveFrom(),
        rule.effectiveUntil(),
        rule.versionNo(),
        rule.status());
  }

  public static TaxRuleDto toDto(TaxRuleService.TaxRuleRecord record) {
    Objects.requireNonNull(record, "record must not be null");
    TaxMode mode = switch (record.taxMode().trim().toUpperCase(Locale.ROOT)) {
      case "EXCLUSIVE", "TAX_EXCLUSIVE" -> TaxMode.TAX_EXCLUSIVE;
      case "INCLUSIVE", "TAX_INCLUSIVE" -> TaxMode.TAX_INCLUSIVE;
      case "NON_TAXABLE", "TAX_EXEMPT" -> TaxMode.NON_TAXABLE;
      default -> throw new IllegalArgumentException("Unsupported taxMode: " + record.taxMode());
    };
    TaxRuleStatus status = TaxRuleStatus.valueOf(record.status().trim().toUpperCase(Locale.ROOT));
    return new TaxRuleDto(
        record.id(),
        record.tenantId(),
        record.jurisdictionCode(),
        record.taxCategoryCode(),
        mode,
        record.taxRate(),
        record.effectiveFrom(),
        record.effectiveTo(),
        record.versionNo(),
        status);
  }

  public static TaxCalculationResultDto toResultDto(TaxRule rule, TaxCalculation calculation) {
    Objects.requireNonNull(rule, "rule must not be null");
    Objects.requireNonNull(calculation, "calculation must not be null");
    return new TaxCalculationResultDto(
        rule.id(),
        rule.versionNo(),
        rule.jurisdictionCode(),
        rule.taxCategoryCode(),
        calculation.taxMode(),
        calculation.taxRate(),
        calculation.netAmount(),
        calculation.taxAmount(),
        calculation.grossAmount(),
        calculation.currency());
  }

  public static TaxSnapshotDto toSnapshotDto(TaxSnapshot snapshot) {
    Objects.requireNonNull(snapshot, "snapshot must not be null");
    return new TaxSnapshotDto(
        snapshot.ruleId(),
        snapshot.ruleVersionNo(),
        snapshot.taxCategoryCode(),
        snapshot.taxModeSnapshot(),
        snapshot.taxRateSnapshot(),
        snapshot.netAmount(),
        snapshot.taxAmount(),
        snapshot.grossAmount(),
        snapshot.currency());
  }

  public static TaxRulePublishedEventDto toPublishedEventDto(TaxRulePublishedDomainEvent event) {
    Objects.requireNonNull(event, "event must not be null");
    return new TaxRulePublishedEventDto(
        event.eventId(),
        TaxEventType.TAX_RULE_PUBLISHED.routingKey(),
        event.occurredAt(),
        event.aggregateId(),
        event.versionNo(),
        event.scope(),
        event.tenantId(),
        event.jurisdictionCode(),
        event.taxCategoryCode(),
        event.taxMode(),
        event.taxRate(),
        event.effectiveFrom(),
        event.effectiveUntil());
  }
}
