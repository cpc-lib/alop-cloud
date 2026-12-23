package com.company.alop.operations.interfaces.mq;

import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.company.alop.operations.infrastructure.mq.OperationsEventRouter;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Consumer;

/** Inbox-guarded inbound event handler for operations integration events. */
public class OperationsInboundEventHandler {

  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider provider;
  private final OperationsEventRouter router;

  public OperationsInboundEventHandler(
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider provider,
      OperationsEventRouter router) {
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.provider = Objects.requireNonNull(provider, "provider must not be null");
    this.router = Objects.requireNonNull(router, "router must not be null");
  }

  /**
   * Handles an event inside the caller-owned transaction. Duplicate deliveries are ignored.
   *
   * @return true when business effects were applied, false when deduplicated
   */
  public boolean handle(
      Connection connection, long tenantId, String consumerGroup, String eventId,
      Long aggregateVersion, String eventType, String payload) throws SQLException {
    Objects.requireNonNull(connection, "connection must not be null");
    if (connection.getAutoCommit()) {
      throw new IllegalStateException("Inbox requires an explicit transaction");
    }
    return inbox.consume(connection, provider.context(), "alop-operations", tenantId,
        consumerGroup, eventId, aggregateVersion,
        conn -> {
          if (eventType != null && !eventType.isBlank()) {
            router.route(eventType, payload);
          }
        });
  }

  public OperationsEventRouter router() {
    return router;
  }
}
