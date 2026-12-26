package cc.ivera.alop.finance.domain.event;

import cc.ivera.alop.finance.api.event.FinanceEventType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record ReceivableOverdueEvent(
    long receivableId,
    long tenantId,
    long customerId,
    LocalDate dueDate,
    BigDecimal outstandingAmount,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return FinanceEventType.RECEIVABLE_OVERDUE.wireName(); }
  @Override public String aggregateType() { return FinanceEventType.RECEIVABLE_OVERDUE.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(receivableId); }
}
