package com.company.alop.billing.interfaces.mq;

import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/**
 * Idempotent RabbitMQ consumer translating {@code sales.billing.requested.v1} events
 * into {@code DRAFT} {@code bill} rows tagged with {@code source_type='SALE'}, {@code milestone_id},
 * and {@code escrow_account_id}.
 */
public class SaleBillingRequestedConsumer {

  public static final String CONSUMER_GROUP = "alop-billing.sale-billing";
  private static final Logger log = LoggerFactory.getLogger(SaleBillingRequestedConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;

  public SaleBillingRequestedConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.internalContextProvider = Objects.requireNonNull(internalContextProvider, "internalContextProvider must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  @RabbitListener(queues = "${alop.billing.consumer.sale-billing-queue:alop-billing.sale-billing}", ackMode = "MANUAL")
  public void onMessage(Message message, Channel channel) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      processPayload(new String(message.getBody(), StandardCharsets.UTF_8));
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed sales.billing.requested.v1 message: {}", ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing sales.billing.requested.v1 message after failure: {}", ex.getMessage());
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
    if (root == null || !"sales.billing.requested.v1".equals(root.path("eventType").asText())) {
      throw new IllegalArgumentException("Unsupported eventType");
    }
    String eventId = root.path("eventId").asText("");
    long tenantId = Long.parseLong(root.path("tenantId").asText("0"));
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    JsonNode data = root.path("data");
    long contractId = data.path("contractId").asLong(0L);
    long customerId = data.path("customerId").asLong(0L);
    long milestoneId = data.path("milestoneId").asLong(0L);
    long escrowAccountId = data.path("escrowAccountId").asLong(0L);
    String milestoneType = data.path("milestoneType").asText("DOWN_PAYMENT").trim().toUpperCase();
    String amountRaw = data.path("plannedAmount").asText("");
    String dueDateRaw = data.path("dueDate").asText("");
    if (eventId.isBlank() || tenantId <= 0 || contractId <= 0 || customerId <= 0
        || milestoneId <= 0 || amountRaw.isBlank() || dueDateRaw.isBlank()) {
      throw new IllegalArgumentException("Missing required sales.billing.requested.v1 fields");
    }
    BigDecimal amount = new BigDecimal(amountRaw).setScale(2, RoundingMode.HALF_UP);
    if (amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("plannedAmount must be positive");
    }
    LocalDate dueDate = LocalDate.parse(dueDateRaw);
    Instant periodStart = dueDate.atStartOfDay().toInstant(ZoneOffset.UTC);

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn, internalContextProvider.context(), "alop-billing", tenantId, CONSUMER_GROUP,
            eventId, aggregateVersion, txConn -> {
              long billId = idGenerator.getAsLong();
              try (PreparedStatement ps = txConn.prepareStatement(
                  "INSERT INTO bill (id, tenant_id, bill_no, agreement_id, customer_id, period_start, period_end, "
                      + "original_amount, adjustment_amount, payable_amount, due_date, status, version, "
                      + "source_type, milestone_id, escrow_account_id) "
                      + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, 'DRAFT', 0, 'SALE', ?, ?)")) {
                ps.setLong(1, billId);
                ps.setLong(2, tenantId);
                ps.setString(3, "SBILL-" + milestoneId);
                ps.setLong(4, contractId);
                ps.setLong(5, customerId);
                ps.setTimestamp(6, Timestamp.from(periodStart));
                ps.setTimestamp(7, Timestamp.from(periodStart));
                ps.setBigDecimal(8, amount);
                ps.setBigDecimal(9, amount);
                ps.setDate(10, Date.valueOf(dueDate));
                ps.setLong(11, milestoneId);
                ps.setObject(12, escrowAccountId > 0 ? escrowAccountId : null);
                ps.executeUpdate();
              }
              try (PreparedStatement item = txConn.prepareStatement(
                  "INSERT INTO bill_item (id, tenant_id, bill_id, charge_type, description, quantity, unit_price, "
                      + "original_amount, discount_amount, final_amount, source_rule_id, calculation_trace) "
                      + "VALUES (?, ?, ?, ?, ?, 1, ?, ?, 0, ?, ?, ?)")) {
                item.setLong(1, idGenerator.getAsLong());
                item.setLong(2, tenantId);
                item.setLong(3, billId);
                item.setString(4, milestoneType);
                item.setString(5, "Presale milestone " + milestoneType);
                item.setBigDecimal(6, amount);
                item.setBigDecimal(7, amount);
                item.setBigDecimal(8, amount);
                item.setLong(9, milestoneId);
                item.setString(10, "{\"eventId\":\"" + eventId + "\",\"sourceType\":\"SALE\"}");
                item.executeUpdate();
              }
            });
        conn.commit();
        committed = true;
        return applied;
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }
}
