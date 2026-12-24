package com.company.alop.tax.domain.event;

import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.api.event.TaxEventType;
import java.time.Instant;
import java.util.Objects;

/**
 * Domain event raised when a tax rule transitions between lifecycle statuses.
 */
public record TaxRuleStatusChangedDomainEvent(
    String eventId,
    String eventType,
    long tenantId,
    long aggregateId,
    int versionNo,
    TaxRuleStatus fromStatus,
    TaxRuleStatus toStatus,
    String reason,
    Instant occurredAt) implements TaxDomainEvent {

  public TaxRuleStatusChangedDomainEvent {
    if (eventId == null || eventId.isBlank() || eventType == null || eventType.isBlank()) {
      throw new IllegalArgumentException("eventId and eventType must not be blank");
    }
    if (tenantId < 0 || aggregateId <= 0 || versionNo <= 0) {
      throw new IllegalArgumentException("rule event identifiers are invalid");
    }
    Objects.requireNonNull(fromStatus, "fromStatus must not be null");
    Objects.requireNonNull(toStatus, "toStatus must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  public static TaxRuleStatusChangedDomainEvent forTransition(
      String eventId,
      long tenantId,
      long ruleId,
      int versionNo,
      TaxRuleStatus fromStatus,
      TaxRuleStatus toStatus,
      String reason,
      Instant occurredAt) {
    String eventType = switch (toStatus) {
      case ACTIVE -> TaxEventType.TAX_RULE_PUBLISHED.routingKey();
      case SUPERSEDED -> TaxEventType.TAX_RULE_SUPERSEDED.routingKey();
      case EXPIRED -> TaxEventType.TAX_RULE_EXPIRED.routingKey();
      case CANCELLED -> TaxEventType.TAX_RULE_CANCELLED.routingKey();
      default -> "tax.rule.status_changed.v1";
    };
    return new TaxRuleStatusChangedDomainEvent(
        eventId, eventType, tenantId, ruleId, versionNo, fromStatus, toStatus, reason, occurredAt);
  }
}
