package com.company.alop.billing.infrastructure.mq;

import com.company.alop.billing.domain.event.BillingDomainEvent;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Publishes {@link BillingDomainEvent} instances into the transactional Outbox table
 * using the caller's active JDBC connection.
 */
public final class BillingOutboxEventPublisher {

  private static final String SOURCE_SERVICE = "alop-billing";

  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;

  public BillingOutboxEventPublisher(
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator) {
    this.outboxStore = Objects.requireNonNull(outboxStore, "outboxStore must not be null");
    this.internalContextProvider = Objects.requireNonNull(
        internalContextProvider, "internalContextProvider must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  public void enqueue(Connection txConnection, BillingDomainEvent event, String traceId) throws SQLException {
    Objects.requireNonNull(txConnection, "txConnection must not be null");
    Objects.requireNonNull(event, "event must not be null");
    String payload = BillingEventEnvelope.toJson(event, traceId);
    OutboxEvent outboxEvent = new OutboxEvent(
        idGenerator.getAsLong(),
        event.tenantId(),
        event.eventId(),
        event.eventType().aggregateType(),
        Long.toString(event.aggregateId()),
        event.aggregateVersion(),
        event.eventType().wireName(),
        BillingEventEnvelope.SCHEMA_VERSION,
        payload);
    outboxStore.enqueue(txConnection, internalContextProvider.context(), SOURCE_SERVICE, outboxEvent);
  }
}
