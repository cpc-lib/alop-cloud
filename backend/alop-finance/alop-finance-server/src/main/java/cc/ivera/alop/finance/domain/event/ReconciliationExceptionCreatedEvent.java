package cc.ivera.alop.finance.domain.event;

import cc.ivera.alop.finance.api.event.FinanceEventType;
import java.time.Instant;

public record ReconciliationExceptionCreatedEvent(
    long exceptionId,
    long tenantId,
    long batchId,
    String exceptionType,
    String severity,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return FinanceEventType.RECONCILIATION_EXCEPTION_CREATED.wireName(); }
  @Override public String aggregateType() { return FinanceEventType.RECONCILIATION_EXCEPTION_CREATED.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(batchId); }
}
