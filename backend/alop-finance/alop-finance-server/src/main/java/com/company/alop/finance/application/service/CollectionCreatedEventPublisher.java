package com.company.alop.finance.application.service;

import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Shared Outbox payload builder for frozen {@code finance.collection.created.v1} events.
 */
public final class CollectionCreatedEventPublisher {

  public static final String EVENT_TYPE = "finance.collection.created.v1";

  private CollectionCreatedEventPublisher() {}

  public static void enqueueIfConfigured(
      Connection conn,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      long tenantId,
      long collectionId,
      String sourceType,
      String sourceId,
      long customerId,
      BigDecimal amount,
      String currency,
      Instant collectedAt) throws SQLException {
    if (outboxStore == null || internalContextProvider == null) {
      return;
    }
    String eventId = "evt-" + UUID.randomUUID();
    String normAmount = amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    String normCurrency = currency == null ? "CNY" : currency.trim().toUpperCase();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"" + EVENT_TYPE + "\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"Collection\",\"aggregateId\":\"" + collectionId
        + "\",\"aggregateVersion\":0"
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + collectedAt
        + "\",\"data\":{\"collectionId\":" + collectionId
        + ",\"sourceType\":\"" + escapeJson(sourceType)
        + "\",\"sourceId\":\"" + escapeJson(sourceId)
        + "\",\"customerId\":" + customerId
        + ",\"amount\":\"" + normAmount
        + "\",\"currency\":\"" + escapeJson(normCurrency)
        + "\",\"collectedAt\":\"" + collectedAt + "\"}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "Collection",
        Long.toString(collectionId), 0L, EVENT_TYPE, "1.0", payload);
    outboxStore.enqueue(conn, internalContextProvider.context(), "alop-finance", evt);
  }

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
