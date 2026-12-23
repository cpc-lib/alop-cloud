package com.company.alop.crm.infrastructure.integration;

import com.company.alop.crm.application.command.CrmEventPublisher;
import com.company.alop.crm.domain.event.DomainEvent;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/** Writes CRM domain events to the transactional Outbox table. */
public class OutboxCrmEventPublisher implements CrmEventPublisher {

  private final DataSource dataSource;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider provider;
  private final LongSupplier ids;

  public OutboxCrmEventPublisher(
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
      String payload = CrmEventEnvelopeSerializer.serialize(eventId, eventId, event);
      OutboxEvent outboxEvent = new OutboxEvent(
          ids.getAsLong(), event.tenantId(), eventId, event.aggregateType(), event.aggregateId(),
          0L, event.eventType(), "1.0", payload);
      try (Connection conn = dataSource.getConnection()) {
        boolean autoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
          outboxStore.enqueue(conn, provider.context(), "alop-crm", outboxEvent);
          conn.commit();
        } catch (RuntimeException | SQLException ex) {
          conn.rollback();
          throw ex;
        } finally {
          conn.setAutoCommit(autoCommit);
        }
      } catch (SQLException ex) {
        throw new IllegalStateException("Failed to enqueue CRM outbox event", ex);
      }
    }
  }
}
