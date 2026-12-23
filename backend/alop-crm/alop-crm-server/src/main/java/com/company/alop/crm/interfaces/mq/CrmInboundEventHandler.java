package com.company.alop.crm.interfaces.mq;

import com.company.alop.crm.infrastructure.mq.CrmEventRouter;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

/** Inbox-guarded inbound event handler for CRM integration events. */
public class CrmInboundEventHandler {

  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider provider;
  private final CrmEventRouter router;

  public CrmInboundEventHandler(
      JdbcInboxDeduplicator inbox, InternalEventContext.Provider provider, CrmEventRouter router) {
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.provider = Objects.requireNonNull(provider, "provider must not be null");
    this.router = Objects.requireNonNull(router, "router must not be null");
  }

  public boolean handle(
      Connection connection, long tenantId, String consumerGroup, String eventId,
      Long aggregateVersion, String eventType, String payload) throws SQLException {
    Objects.requireNonNull(connection, "connection must not be null");
    if (connection.getAutoCommit()) {
      throw new IllegalStateException("Inbox requires an explicit transaction");
    }
    return inbox.consume(connection, provider.context(), "alop-crm", tenantId, consumerGroup,
        eventId, aggregateVersion, conn -> {
          if (eventType != null && !eventType.isBlank()) {
            router.route(eventType, payload);
          }
        });
  }
}
