package cc.ivera.alop.finance.domain.event;

import cc.ivera.alop.finance.api.event.FinanceEventType;
import java.math.BigDecimal;
import java.time.Instant;

public record CollectionCreatedEvent(
    long collectionId,
    long tenantId,
    String sourceType,
    String sourceId,
    long customerId,
    BigDecimal amount,
    String currency,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return FinanceEventType.COLLECTION_CREATED.wireName(); }
  @Override public String aggregateType() { return FinanceEventType.COLLECTION_CREATED.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(collectionId); }
}
