package com.company.alop.agreement.infrastructure.mq;

import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Set;
import javax.sql.DataSource;

/**
 * Idempotent inbox handler for agreement-consumed events
 * (finance.collection.created.v1, asset.resource.sold.v1). Effects and inbox state share one tx.
 */
public class AgreementInboxEventHandler {

  public static final String CONSUMER_GROUP = "alop-agreement.inbound-events";
  public static final Set<String> SUPPORTED_EVENTS = Set.of(
      "finance.collection.created.v1", "asset.resource.sold.v1");

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;

  public AgreementInboxEventHandler(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.internalContextProvider = internalContextProvider;
  }

  /** Returns true when applied for the first time, false for a duplicate delivery. */
  public boolean handle(String payloadJson) throws SQLException {
    JsonNode root;
    try {
      root = MAPPER.readTree(payloadJson);
    } catch (Exception ex) {
      throw new IllegalArgumentException("Invalid agreement inbound event JSON", ex);
    }
    if (root == null) throw new IllegalArgumentException("Empty agreement inbound event");
    String eventType = root.path("eventType").asText("");
    if (!SUPPORTED_EVENTS.contains(eventType)) {
      throw new IllegalArgumentException("Unsupported agreement inbound eventType: " + eventType);
    }
    String eventId = root.path("eventId").asText("");
    String tenantRaw = root.path("tenantId").asText("");
    if (eventId.isBlank() || eventId.length() > 64) {
      throw new IllegalArgumentException("Invalid eventId");
    }
    long tenantId;
    try {
      tenantId = Long.parseLong(tenantRaw);
    } catch (NumberFormatException ex) {
      throw new IllegalArgumentException("Invalid tenantId", ex);
    }
    if (tenantId <= 0) throw new IllegalArgumentException("Invalid tenantId");
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    if (aggregateVersion < 0) throw new IllegalArgumentException("Invalid aggregateVersion");
    if (internalContextProvider == null) {
      throw new IllegalStateException("InternalEventContext.Provider is not configured");
    }

    try (Connection connection = dataSource.getConnection()) {
      boolean previousAutoCommit = connection.getAutoCommit();
      connection.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            connection, internalContextProvider.context(), "alop-agreement", tenantId,
            CONSUMER_GROUP, eventId, aggregateVersion,
            txConn -> { /* consumed fact is recorded by inbox; domain projections refresh on query */ });
        connection.commit();
        committed = true;
        return applied;
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try {
            connection.rollback();
            rolledBack = true;
          } catch (SQLException rb) {
            ex.addSuppressed(rb);
          }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try {
            connection.setAutoCommit(previousAutoCommit);
          } catch (SQLException ignored) {
            // connection closing
          }
        }
      }
    }
  }
}
