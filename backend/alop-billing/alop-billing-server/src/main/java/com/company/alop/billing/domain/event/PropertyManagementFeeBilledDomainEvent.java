package com.company.alop.billing.domain.event;

import com.company.alop.billing.api.event.BillingEventType;
import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.time.Instant;

public record PropertyManagementFeeBilledDomainEvent(
    String eventId,
    long tenantId,
    long billId,
    long aggregateVersion,
    String billNo,
    BigDecimal chargeableAreaSnapshot,
    int rateVersion,
    BigDecimal amount,
    String currency,
    Instant occurredAt)
    implements BillingDomainEvent {

  public PropertyManagementFeeBilledDomainEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || billId <= 0 || aggregateVersion < 0
        || billNo == null || billNo.isBlank()
        || chargeableAreaSnapshot == null || chargeableAreaSnapshot.signum() < 0
        || rateVersion <= 0 || amount == null || amount.signum() < 0
        || currency == null || currency.length() != 3 || occurredAt == null) {
      throw new BillingDomainException(
          "PROPERTY_FEE_EVENT_INVALID", "Invalid PropertyManagementFeeBilledDomainEvent");
    }
  }

  @Override
  public BillingEventType eventType() {
    return BillingEventType.PROPERTY_FEE_BILLED;
  }

  @Override
  public long aggregateId() {
    return billId;
  }
}
