package com.company.alop.agreement.infrastructure.integration;

import com.company.alop.agreement.application.handler.AgreementEventPublisher;
import com.company.alop.agreement.domain.event.DomainEvent;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementSessionSupport;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Writes domain events into mq_outbox using the caller's transaction connection when present so
 * state changes and outbox rows commit atomically.
 */
public class OutboxAgreementEventPublisher implements AgreementEventPublisher {

  private final DataSource dataSource;
  private final MybatisAgreementSessionSupport sessionSupport;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;

  public OutboxAgreementEventPublisher(
      DataSource dataSource,
      MybatisAgreementSessionSupport sessionSupport,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sessionSupport = sessionSupport;
    this.outboxStore = Objects.requireNonNull(outboxStore, "outboxStore must not be null");
    this.internalContextProvider = internalContextProvider;
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  @Override
  public void publish(List<DomainEvent> events) {
    if (events == null || events.isEmpty()) return;
    if (internalContextProvider == null) return;
    Connection txConnection = sessionSupport == null ? null : sessionSupport.currentConnection();
    if (txConnection != null) {
      try {
        for (DomainEvent event : events) {
          enqueue(txConnection, event);
        }
      } catch (SQLException ex) {
        throw new IllegalStateException("Failed to append agreement outbox event", ex);
      }
      return;
    }
    try (Connection connection = dataSource.getConnection()) {
      boolean previousAutoCommit = connection.getAutoCommit();
      connection.setAutoCommit(false);
      boolean committed = false;
      try {
        for (DomainEvent event : events) {
          enqueue(connection, event);
        }
        connection.commit();
        committed = true;
      } catch (SQLException | RuntimeException ex) {
        if (!committed) {
          try {
            connection.rollback();
          } catch (SQLException rb) {
            ex.addSuppressed(rb);
          }
        }
        throw ex;
      } finally {
        try {
          connection.setAutoCommit(previousAutoCommit);
        } catch (SQLException ignored) {
          // connection is about to be closed
        }
      }
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to open connection for agreement outbox", ex);
    }
  }

  private void enqueue(Connection connection, DomainEvent event) throws SQLException {
    String eventId = "evt-" + UUID.randomUUID();
    String payload = AgreementEventEnvelopeSerializer.serialize(event, eventId);
    OutboxEvent record = new OutboxEvent(
        idGenerator.getAsLong(), event.tenantId(), eventId, event.aggregateType(),
        event.aggregateId(), event.aggregateVersion(), event.eventType(), "1.0", payload);
    outboxStore.enqueue(connection, internalContextProvider.context(), "alop-agreement", record);
  }
}
