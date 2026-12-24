package com.company.alop.billing.domain.event;

import com.company.alop.billing.api.event.BillingEventType;
import com.company.alop.billing.domain.model.BillingDomainException;
import java.time.Instant;

public record BillCancelledDomainEvent(
    String eventId,
    long tenantId,
    long billId,
    long aggregateVersion,
    String billNo,
    String reason,
    Instant occurredAt)
    implements BillingDomainEvent {

  public BillCancelledDomainEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || billId <= 0 || aggregateVersion < 0
        || billNo == null || billNo.isBlank() || reason == null || reason.isBlank() || occurredAt == null) {
      throw new BillingDomainException("BILL_CANCELLED_EVENT_INVALID", "Invalid BillCancelledDomainEvent");
    }
  }

  @Override
  public BillingEventType eventType() {
    return BillingEventType.BILL_CANCELLED;
  }

  @Override
  public long aggregateId() {
    return billId;
  }
}
