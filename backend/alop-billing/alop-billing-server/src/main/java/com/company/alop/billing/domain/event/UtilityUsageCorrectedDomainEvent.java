package com.company.alop.billing.domain.event;

import com.company.alop.billing.api.event.BillingEventType;
import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.time.Instant;

public record UtilityUsageCorrectedDomainEvent(
    String eventId,
    long tenantId,
    long billId,
    long aggregateVersion,
    long originalUsagePeriodId,
    long correctedUsagePeriodId,
    BigDecimal deltaUsage,
    String reason,
    Instant occurredAt)
    implements BillingDomainEvent {

  public UtilityUsageCorrectedDomainEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || billId <= 0 || aggregateVersion < 0
        || originalUsagePeriodId <= 0 || correctedUsagePeriodId <= 0
        || originalUsagePeriodId == correctedUsagePeriodId
        || deltaUsage == null || reason == null || reason.isBlank() || occurredAt == null) {
      throw new BillingDomainException(
          "UTILITY_USAGE_CORRECTED_EVENT_INVALID", "Invalid UtilityUsageCorrectedDomainEvent");
    }
  }

  @Override
  public BillingEventType eventType() {
    return BillingEventType.UTILITY_USAGE_CORRECTED;
  }

  @Override
  public long aggregateId() {
    return billId;
  }
}
