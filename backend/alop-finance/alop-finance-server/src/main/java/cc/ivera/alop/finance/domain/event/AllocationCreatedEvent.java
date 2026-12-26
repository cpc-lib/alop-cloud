package cc.ivera.alop.finance.domain.event;

import cc.ivera.alop.finance.api.event.FinanceEventType;
import java.math.BigDecimal;
import java.time.Instant;

public record AllocationCreatedEvent(
    long allocationId,
    long tenantId,
    long collectionId,
    long receivableId,
    BigDecimal amount,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return FinanceEventType.ALLOCATION_CREATED.wireName(); }
  @Override public String aggregateType() { return FinanceEventType.ALLOCATION_CREATED.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(allocationId); }
}
