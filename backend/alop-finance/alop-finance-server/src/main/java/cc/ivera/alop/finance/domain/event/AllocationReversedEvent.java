package cc.ivera.alop.finance.domain.event;

import cc.ivera.alop.finance.api.event.FinanceEventType;
import java.math.BigDecimal;
import java.time.Instant;

public record AllocationReversedEvent(
    long reversalId,
    long tenantId,
    long originalAllocationId,
    BigDecimal amount,
    String reason,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return FinanceEventType.ALLOCATION_REVERSED.wireName(); }
  @Override public String aggregateType() { return FinanceEventType.ALLOCATION_REVERSED.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(originalAllocationId); }
}
