package com.company.alop.finance.interfaces.mq;

import com.company.alop.finance.application.service.CollectionCreatedEventPublisher;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/**
 * Idempotent RabbitMQ consumer translating {@code payment.payment.succeeded.v1} events
 * into {@code alop_finance.collection_record} rows inside a single local transaction guarded
 * by {@link JdbcInboxDeduplicator} and {@code uk_collection_source}.
 */
public class PaymentSucceededConsumer {

  public static final String CONSUMER_GROUP = "alop-finance.payment-succeeded";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;

  public PaymentSucceededConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock) {
    this(dataSource, inbox, internalContextProvider, idGenerator, clock, null);
  }

  public PaymentSucceededConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.internalContextProvider = Objects.requireNonNull(internalContextProvider, "internalContextProvider must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.outboxStore = outboxStore;
  }

  @RabbitListener(queues = "${alop.finance.consumer.payment-succeeded-queue:alop-finance.payment-succeeded}", ackMode = "MANUAL")
  public void onMessage(Message message, Channel channel) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      String payload = new String(message.getBody(), java.nio.charset.StandardCharsets.UTF_8);
      processPayload(payload);
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      // Poison payload: reject without requeue.
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      // Transient failure: requeue for at-least-once retry.
      channel.basicNack(tag, false, true);
    }
  }

  public boolean processPayload(String payloadJson) throws SQLException {
    JsonNode root;
    try {
      root = MAPPER.readTree(payloadJson);
    } catch (Exception ex) {
      throw new IllegalArgumentException("Invalid JSON event payload", ex);
    }
    if (root == null || !"payment.payment.succeeded.v1".equals(root.path("eventType").asText())) {
      throw new IllegalArgumentException("Unsupported eventType");
    }
    String eventId = root.path("eventId").asText("");
    long tenantId = parsePositiveLong(root.path("tenantId").asText(""), "tenantId");
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    JsonNode data = root.path("data");
    long txId = data.path("transactionId").asLong(0L);
    long customerId = data.path("customerId").asLong(0L);
    String paymentNo = data.path("paymentNo").asText("");
    String currency = data.path("currency").asText("CNY").trim().toUpperCase();
    String amountRaw = data.path("amount").asText("");
    if (eventId.isBlank() || txId <= 0 || customerId <= 0 || paymentNo.isBlank() || amountRaw.isBlank()) {
      throw new IllegalArgumentException("Missing required payment.payment.succeeded.v1 fields");
    }
    BigDecimal amount = new BigDecimal(amountRaw);
    if (amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("Payment event amount must be positive");
    }
    Instant paidAt = data.hasNonNull("paidAt") ? Instant.parse(data.path("paidAt").asText()) : clock.instant();

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn,
            internalContextProvider.context(),
            "alop-finance",
            tenantId,
            CONSUMER_GROUP,
            eventId,
            aggregateVersion,
            txConn -> insertCollection(txConn, tenantId, txId, customerId, paymentNo, currency, amount, paidAt));
        conn.commit();
        committed = true;
        return applied;
      } catch (SQLException | RuntimeException | Error ex) {
        try {
          conn.rollback();
          rolledBack = true;
        } catch (SQLException rbEx) {
          ex.addSuppressed(rbEx);
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  private void insertCollection(
      Connection conn,
      long tenantId,
      long txId,
      long customerId,
      String paymentNo,
      String currency,
      BigDecimal amount,
      Instant paidAt) throws SQLException {
    long collectionId = idGenerator.getAsLong();
    String collectionNo = "COL-PAY-" + txId;
    try (PreparedStatement ps = conn.prepareStatement(
        "INSERT INTO collection_record (id, tenant_id, collection_no, customer_id, collection_type, "
            + "source_type, source_id, currency, amount, allocated_amount, unallocated_amount, "
            + "collection_date, status, version) "
            + "VALUES (?, ?, ?, ?, 'ONLINE_PAYMENT', 'PAYMENT_TRANSACTION', ?, ?, ?, 0, ?, ?, 'UNALLOCATED', 0)")) {
      ps.setLong(1, collectionId);
      ps.setLong(2, tenantId);
      ps.setString(3, collectionNo);
      ps.setLong(4, customerId);
      ps.setLong(5, txId);
      ps.setString(6, currency);
      ps.setBigDecimal(7, amount);
      ps.setBigDecimal(8, amount);
      ps.setTimestamp(9, Timestamp.from(paidAt));
      ps.executeUpdate();
    }
    CollectionCreatedEventPublisher.enqueueIfConfigured(
        conn, outboxStore, internalContextProvider, idGenerator,
        tenantId, collectionId, "PAYMENT_TRANSACTION", Long.toString(txId),
        customerId, amount, currency, paidAt);
  }

  private static long parsePositiveLong(String raw, String label) {
    if (raw == null || !raw.matches("[1-9][0-9]*")) {
      throw new IllegalArgumentException("Invalid " + label);
    }
    return Long.parseLong(raw);
  }
}
