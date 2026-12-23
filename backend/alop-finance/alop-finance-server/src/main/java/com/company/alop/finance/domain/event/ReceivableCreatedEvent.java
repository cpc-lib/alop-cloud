package com.company.alop.finance.domain.event;

import com.company.alop.finance.api.event.FinanceEventType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record ReceivableCreatedEvent(
    long receivableId,
    long tenantId,
    long customerId,
    long agreementId,
    String chargeType,
    LocalDate dueDate,
    BigDecimal amount,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return FinanceEventType.RECEIVABLE_CREATED.wireName(); }
  @Override public String aggregateType() { return FinanceEventType.RECEIVABLE_CREATED.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(receivableId); }
}
