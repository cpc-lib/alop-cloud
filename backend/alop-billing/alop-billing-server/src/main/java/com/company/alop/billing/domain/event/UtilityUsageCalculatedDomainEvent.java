package com.company.alop.billing.domain.event;

import com.company.alop.billing.api.event.BillingEventType;
import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.time.Instant;

public record UtilityUsageCalculatedDomainEvent(
    String eventId,
    long tenantId,
    long usagePeriodId,
    long aggregateVersion,
    long meterId,
    String utilityType,
    BigDecimal billableUsage,
    long tariffPlanId,
    int tariffVersion,
    Instant occurredAt)
    implements BillingDomainEvent {

  public UtilityUsageCalculatedDomainEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || usagePeriodId <= 0
        || aggregateVersion < 0 || meterId <= 0 || utilityType == null || utilityType.isBlank()
        || billableUsage == null || billableUsage.signum() < 0
        || tariffPlanId <= 0 || tariffVersion <= 0 || occurredAt == null) {
      throw new BillingDomainException(
          "UTILITY_USAGE_EVENT_INVALID", "Invalid UtilityUsageCalculatedDomainEvent");
    }
  }

  @Override
  public BillingEventType eventType() {
    return BillingEventType.UTILITY_USAGE_CALCULATED;
  }

  @Override
  public long aggregateId() {
    return usagePeriodId;
  }
}
