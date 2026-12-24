package com.company.alop.tax.api.event;

import com.company.alop.tax.api.enums.TaxMode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Event payload for {@code tax.rule.published.v1} (TAX DOMAIN SPEC section 5).
 */
public record TaxRulePublishedEventDto(
    String eventId,
    String eventType,
    Instant occurredAt,
    long ruleId,
    int versionNo,
    String scope,
    long tenantId,
    String jurisdictionCode,
    String taxCategoryCode,
    TaxMode taxMode,
    BigDecimal taxRate,
    Instant effectiveFrom,
    Instant effectiveUntil) {

  public TaxRulePublishedEventDto {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    if (eventType == null || eventType.isBlank()) {
      eventType = TaxEventType.TAX_RULE_PUBLISHED.routingKey();
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    if (ruleId <= 0 || versionNo <= 0 || tenantId < 0) {
      throw new IllegalArgumentException("rule identifiers are invalid");
    }
    if (scope == null || scope.isBlank()) {
      scope = tenantId == 0L ? "platform" : "tenant";
    }
    Objects.requireNonNull(jurisdictionCode, "jurisdictionCode must not be null");
    Objects.requireNonNull(taxCategoryCode, "taxCategoryCode must not be null");
    Objects.requireNonNull(taxMode, "taxMode must not be null");
    Objects.requireNonNull(taxRate, "taxRate must not be null");
    Objects.requireNonNull(effectiveFrom, "effectiveFrom must not be null");
  }
}
