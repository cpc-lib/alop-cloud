package com.company.alop.tax.domain.event;

import com.company.alop.tax.api.enums.TaxMode;
import com.company.alop.tax.api.event.TaxEventType;
import com.company.alop.tax.domain.taxrule.TaxRule;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Domain event raised when a tax rule version is published and frozen as ACTIVE.
 */
public record TaxRulePublishedDomainEvent(
    String eventId,
    long tenantId,
    long aggregateId,
    int versionNo,
    String jurisdictionCode,
    String taxCategoryCode,
    TaxMode taxMode,
    BigDecimal taxRate,
    Instant effectiveFrom,
    Instant effectiveUntil,
    Instant occurredAt) implements TaxDomainEvent {

  public TaxRulePublishedDomainEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    if (tenantId < 0 || aggregateId <= 0 || versionNo <= 0) {
      throw new IllegalArgumentException("rule event identifiers are invalid");
    }
    Objects.requireNonNull(jurisdictionCode, "jurisdictionCode must not be null");
    Objects.requireNonNull(taxCategoryCode, "taxCategoryCode must not be null");
    Objects.requireNonNull(taxMode, "taxMode must not be null");
    Objects.requireNonNull(taxRate, "taxRate must not be null");
    Objects.requireNonNull(effectiveFrom, "effectiveFrom must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  public static TaxRulePublishedDomainEvent from(String eventId, TaxRule rule, Instant occurredAt) {
    Objects.requireNonNull(rule, "rule must not be null");
    return new TaxRulePublishedDomainEvent(
        eventId,
        rule.tenantId(),
        rule.id(),
        rule.versionNo(),
        rule.jurisdictionCode(),
        rule.taxCategoryCode(),
        rule.taxMode(),
        rule.taxRate(),
        rule.effectiveFrom(),
        rule.effectiveUntil(),
        occurredAt);
  }

  @Override
  public String eventType() {
    return TaxEventType.TAX_RULE_PUBLISHED.routingKey();
  }

  public String scope() {
    return tenantId == 0L ? "platform" : "tenant";
  }
}
