package com.company.alop.finance.infrastructure.integration;

import com.company.alop.finance.application.command.FinanceEventPublisher;
import com.company.alop.finance.domain.event.DomainEvent;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/** Writes finance domain events to the transactional Outbox table. */
public class OutboxFinanceEventPublisher implements FinanceEventPublisher {

  private final DataSource dataSource;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider provider;
  private final LongSupplier ids;

  public OutboxFinanceEventPublisher(
      DataSource dataSource, JdbcOutboxStore outboxStore,
      InternalEventContext.Provider provider, LongSupplier ids) {
    this.dataSource = dataSource;
    this.outboxStore = outboxStore;
    this.provider = provider;
    this.ids = ids;
  }

  @Override
  public void publish(List<DomainEvent> events) {
    if (events == null || events.isEmpty() || dataSource == null || outboxStore == null || provider == null) {
      return;
    }
    for (DomainEvent event : events) {
      String eventId = "evt-" + UUID.randomUUID();
      String payload = FinanceEventEnvelopeSerializer.serialize(eventId, eventId, event);
      OutboxEvent outboxEvent = new OutboxEvent(
          ids.getAsLong(), event.tenantId(), eventId, event.aggregateType(), event.aggregateId(),
          0L, event.eventType(), "1.0", payload);
      try (Connection conn = dataSource.getConnection()) {
        boolean autoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
          outboxStore.enqueue(conn, provider.context(), "alop-finance", outboxEvent);
          conn.commit();
        } catch (RuntimeException | SQLException ex) {
          conn.rollback();
          throw ex;
        } finally {
          conn.setAutoCommit(autoCommit);
        }
      } catch (SQLException ex) {
        throw new IllegalStateException("Failed to enqueue finance outbox event", ex);
      }
    }
  }
}
