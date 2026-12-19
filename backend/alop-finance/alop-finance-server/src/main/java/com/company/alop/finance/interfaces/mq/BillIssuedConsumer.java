package com.company.alop.finance.interfaces.mq;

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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/**
 * Idempotent RabbitMQ consumer translating {@code billing.bill.issued.v1} events
 * into {@code alop_finance.receivable} rows inside a single local transaction guarded
 * by {@link JdbcInboxDeduplicator} and {@code uk_recv_bill_charge}.
 */
public class BillIssuedConsumer {

  public static final String CONSUMER_GROUP = "alop-finance.bill-issued";
  private static final Logger log = LoggerFactory.getLogger(BillIssuedConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public BillIssuedConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.internalContextProvider = Objects.requireNonNull(internalContextProvider, "internalContextProvider must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @RabbitListener(queues = "${alop.finance.consumer.bill-issued-queue:alop-finance.bill-issued}", ackMode = "MANUAL")
  public void onMessage(Message message, Channel channel) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      String payload = new String(message.getBody(), StandardCharsets.UTF_8);
      processPayload(payload);
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed billing.bill.issued.v1 message: {}", ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing billing.bill.issued.v1 message after transient failure: {}", ex.getMessage());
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
    if (root == null || !"billing.bill.issued.v1".equals(root.path("eventType").asText())) {
      throw new IllegalArgumentException("Unsupported eventType");
    }
    String eventId = root.path("eventId").asText("");
    long tenantId = parsePositiveLong(root.path("tenantId").asText(""), "tenantId");
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    JsonNode data = root.path("data");
    long billId = data.path("billId").asLong(0L);
    long agreementId = data.path("agreementId").asLong(0L);
    long customerId = data.path("customerId").asLong(0L);
    String chargeType = data.path("chargeType").asText("").trim().toUpperCase();
    String dueDateRaw = data.path("dueDate").asText("");
    String amountRaw = data.path("payableAmount").asText("");
    if (eventId.isBlank() || billId <= 0 || agreementId <= 0 || customerId <= 0
        || chargeType.isBlank() || dueDateRaw.isBlank() || amountRaw.isBlank()) {
      throw new IllegalArgumentException("Missing required billing.bill.issued.v1 fields");
    }
    BigDecimal payableAmount = new BigDecimal(amountRaw).setScale(2, RoundingMode.HALF_UP);
    if (payableAmount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("Bill payableAmount must be positive");
    }
    LocalDate dueDate = LocalDate.parse(dueDateRaw);
    Instant now = clock.instant();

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
            txConn -> insertReceivable(
                txConn, tenantId, billId, agreementId, customerId, chargeType, dueDate, payableAmount, now));
        conn.commit();
        committed = true;
        return applied;
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  private void insertReceivable(
      Connection conn, long tenantId, long billId, long agreementId, long customerId,
      String chargeType, LocalDate dueDate, BigDecimal payableAmount, Instant now) throws SQLException {
    String receivableNo = "RECV-B-" + billId + "-" + chargeType;
    if (receivableNo.length() > 64) {
      receivableNo = receivableNo.substring(0, 64);
    }
    try (PreparedStatement ps = conn.prepareStatement(
        "INSERT INTO receivable (id, tenant_id, receivable_no, customer_id, agreement_id, bill_id, "
            + "charge_type, due_date, original_amount, adjustment_amount, receivable_amount, "
            + "allocated_amount, outstanding_amount, status, version, created_at, updated_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, 0, ?, 'OPEN', 0, ?, ?)")) {
      ps.setLong(1, idGenerator.getAsLong());
      ps.setLong(2, tenantId);
      ps.setString(3, receivableNo);
      ps.setLong(4, customerId);
      ps.setLong(5, agreementId);
      ps.setLong(6, billId);
      ps.setString(7, chargeType);
      ps.setDate(8, Date.valueOf(dueDate));
      ps.setBigDecimal(9, payableAmount);
      ps.setBigDecimal(10, payableAmount);
      ps.setBigDecimal(11, payableAmount);
      ps.setTimestamp(12, Timestamp.from(now));
      ps.setTimestamp(13, Timestamp.from(now));
      ps.executeUpdate();
    }
  }

  private static long parsePositiveLong(String raw, String label) {
    if (raw == null || !raw.matches("[1-9][0-9]*")) {
      throw new IllegalArgumentException("Invalid " + label);
    }
    return Long.parseLong(raw);
  }
}
