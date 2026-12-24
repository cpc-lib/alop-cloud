package com.company.alop.tax.interfaces.mq;

import com.company.alop.tax.infrastructure.mq.TaxEventEnvelope;
import java.time.Clock;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * MQ interface bridge wrapping {@link TaxEventEnvelope} payloads into {@link TaxDomainEventMessage}
 * with in-process idempotency deduplication by {@code eventType:aggregateId:eventId}.
 */
public class TaxRuleEventPublisherBridge {

  private final Consumer<TaxDomainEventMessage> transport;
  private final Clock clock;
  private final Set<String> dispatchedKeys = ConcurrentHashMap.newKeySet();

  public TaxRuleEventPublisherBridge(Consumer<TaxDomainEventMessage> transport, Clock clock) {
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public boolean dispatch(TaxEventEnvelope envelope) {
    Objects.requireNonNull(envelope, "envelope must not be null");
    String idempotencyKey = envelope.eventType() + ":" + envelope.aggregateId() + ":" + envelope.eventId();
    if (!dispatchedKeys.add(idempotencyKey)) {
      return false;
    }
    TaxDomainEventMessage message = new TaxDomainEventMessage(
        envelope.eventId(),
        envelope.routingKey(),
        envelope.eventType(),
        envelope.tenantId(),
        idempotencyKey,
        clock.instant(),
        envelope.payloadJson());
    transport.accept(message);
    return true;
  }
}
