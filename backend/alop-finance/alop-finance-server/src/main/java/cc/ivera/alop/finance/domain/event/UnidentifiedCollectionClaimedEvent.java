package cc.ivera.alop.finance.domain.event;

import cc.ivera.alop.finance.api.event.FinanceEventType;
import java.time.Instant;

public record UnidentifiedCollectionClaimedEvent(
    long unidentifiedCollectionId,
    long tenantId,
    long collectionId,
    long customerId,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return FinanceEventType.UNIDENTIFIED_COLLECTION_CLAIMED.wireName(); }
  @Override public String aggregateType() { return FinanceEventType.UNIDENTIFIED_COLLECTION_CLAIMED.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(unidentifiedCollectionId); }
}
