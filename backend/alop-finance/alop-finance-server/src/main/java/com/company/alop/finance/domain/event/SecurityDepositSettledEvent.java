package com.company.alop.finance.domain.event;

import com.company.alop.finance.api.event.FinanceEventType;
import java.math.BigDecimal;
import java.time.Instant;

public record SecurityDepositSettledEvent(
    long depositAccountId,
    long tenantId,
    long agreementId,
    BigDecimal refundedAmount,
    BigDecimal deductedAmount,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return FinanceEventType.SECURITY_DEPOSIT_SETTLED.wireName(); }
  @Override public String aggregateType() { return FinanceEventType.SECURITY_DEPOSIT_SETTLED.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(depositAccountId); }
}
