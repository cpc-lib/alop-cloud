package com.company.alop.tax.domain.event;

import com.company.alop.tax.api.event.TaxEventType;
import java.time.Instant;
import java.util.Objects;

/**
 * Domain event raised when a tax category is created or deactivated.
 */
public record TaxCategoryChangedDomainEvent(
    String eventId,
    long tenantId,
    long aggregateId,
    String categoryCode,
    String categoryName,
    boolean active,
    Instant occurredAt) implements TaxDomainEvent {

  public TaxCategoryChangedDomainEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    if (tenantId < 0 || aggregateId <= 0) {
      throw new IllegalArgumentException("category event identifiers are invalid");
    }
    if (categoryCode == null || categoryCode.isBlank() || categoryName == null || categoryName.isBlank()) {
      throw new IllegalArgumentException("categoryCode and categoryName must not be blank");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public String eventType() {
    return active
        ? TaxEventType.TAX_CATEGORY_CREATED.routingKey()
        : TaxEventType.TAX_CATEGORY_DEACTIVATED.routingKey();
  }
}
