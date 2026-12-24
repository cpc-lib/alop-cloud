package com.company.alop.billing.domain.event;

import com.company.alop.billing.api.event.BillingEventType;
import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record BillIssuedDomainEvent(
    String eventId,
    long tenantId,
    long billId,
    long aggregateVersion,
    String billNo,
    long agreementId,
    long customerId,
    String chargeType,
    LocalDate dueDate,
    BigDecimal payableAmount,
    String currency,
    Instant occurredAt)
    implements BillingDomainEvent {

  public BillIssuedDomainEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || billId <= 0 || aggregateVersion < 0
        || billNo == null || billNo.isBlank() || agreementId <= 0 || customerId <= 0
        || chargeType == null || chargeType.isBlank() || dueDate == null
        || payableAmount == null || payableAmount.signum() < 0
        || currency == null || currency.length() != 3 || occurredAt == null) {
      throw new BillingDomainException("BILL_ISSUED_EVENT_INVALID", "Invalid BillIssuedDomainEvent");
    }
  }

  @Override
  public BillingEventType eventType() {
    return BillingEventType.BILL_ISSUED;
  }

  @Override
  public long aggregateId() {
    return billId;
  }
}
