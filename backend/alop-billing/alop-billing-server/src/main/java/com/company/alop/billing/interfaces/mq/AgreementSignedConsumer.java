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
 * Idempotent RabbitMQ consumer translating {@code agreement.agreement.signed.v1} events
 * into an initial {@code DRAFT} bill + traceable {@code bill_item} inside the same JDBC
 * transaction guarded by {@link JdbcInboxDeduplicator} and {@code uk_bill}.
 */
public class AgreementSignedConsumer {

  public static final String CONSUMER_GROUP = "alop-billing.agreement-signed";
  private static final Logger log = LoggerFactory.getLogger(AgreementSignedConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;

  public AgreementSignedConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.internalContextProvider = Objects.requireNonNull(internalContextProvider, "internalContextProvider must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  @RabbitListener(queues = "${alop.billing.consumer.agreement-signed-queue:alop-billing.agreement-signed}", ackMode = "MANUAL")
  public void onMessage(Message message, Channel channel) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      String payload = new String(message.getBody(), StandardCharsets.UTF_8);
      processPayload(payload);
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed agreement.agreement.signed.v1 message: {}", ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing agreement.agreement.signed.v1 message after transient failure: {}", ex.getMessage());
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
    if (root == null || !"agreement.agreement.signed.v1".equals(root.path("eventType").asText())) {
      throw new IllegalArgumentException("Unsupported eventType");
    }
    String eventId = root.path("eventId").asText("");
    long tenantId = parsePositiveLong(root.path("tenantId").asText(""), "tenantId");
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    JsonNode data = root.path("data");
    long agreementId = data.path("agreementId").asLong(0L);
    String agreementNo = data.path("agreementNo").asText("");
    long customerId = data.path("customerId").asLong(0L);
    String agreementType = data.path("agreementType").asText("LEASE").trim().toUpperCase();
    String startRaw = data.path("startTime").asText("");
    String endRaw = data.path("endTime").asText("");
    String amountRaw = data.path("totalAmount").asText("");
    if (eventId.isBlank() || agreementId <= 0 || agreementNo.isBlank() || customerId <= 0
        || startRaw.isBlank() || endRaw.isBlank() || amountRaw.isBlank()) {
      throw new IllegalArgumentException("Missing required agreement.agreement.signed.v1 fields");
    }
    BigDecimal totalAmount = new BigDecimal(amountRaw).setScale(2, RoundingMode.HALF_UP);
    if (totalAmount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("Agreement totalAmount must be positive");
    }
    Instant periodStart = Instant.parse(startRaw);
    Instant periodEnd = Instant.parse(endRaw);
    LocalDate dueDate = periodStart.atZone(ZoneOffset.UTC).toLocalDate();

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn,
            internalContextProvider.context(),
            "alop-billing",
            tenantId,
            CONSUMER_GROUP,
            eventId,
            aggregateVersion,
            txConn -> insertDraftBill(
                txConn, tenantId, agreementId, agreementNo, customerId, agreementType,
                periodStart, periodEnd, dueDate, totalAmount, eventId));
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

  private void insertDraftBill(
      Connection conn, long tenantId, long agreementId, String agreementNo, long customerId,
      String agreementType, Instant periodStart, Instant periodEnd, LocalDate dueDate,
      BigDecimal totalAmount, String eventId) throws SQLException {
    long billId = idGenerator.getAsLong();
    String billNo = "BILL-AG-" + agreementId;
    try (PreparedStatement ps = conn.prepareStatement(
        "INSERT INTO bill (id, tenant_id, bill_no, agreement_id, customer_id, period_start, period_end, "
            + "original_amount, adjustment_amount, payable_amount, due_date, status, version) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, 'DRAFT', 0)")) {
      ps.setLong(1, billId);
      ps.setLong(2, tenantId);
      ps.setString(3, billNo);
      ps.setLong(4, agreementId);
      ps.setLong(5, customerId);
      ps.setTimestamp(6, Timestamp.from(periodStart));
      ps.setTimestamp(7, Timestamp.from(periodEnd));
      ps.setBigDecimal(8, totalAmount);
      ps.setBigDecimal(9, totalAmount);
      ps.setDate(10, Date.valueOf(dueDate));
      ps.executeUpdate();
    }
    String chargeType = "LEASE".equals(agreementType) ? "RENT" : "CONTRACT_TOTAL";
    String traceJson = "{\"sourceEvent\":\"agreement.agreement.signed.v1\",\"eventId\":\""
        + escapeJson(eventId) + "\",\"agreementId\":" + agreementId
        + ",\"agreementNo\":\"" + escapeJson(agreementNo) + "\"}";
    try (PreparedStatement ps = conn.prepareStatement(
        "INSERT INTO bill_item (id, tenant_id, bill_id, charge_type, description, quantity, unit_price, "
            + "original_amount, discount_amount, final_amount, source_rule_id, calculation_trace) "
            + "VALUES (?, ?, ?, ?, ?, 1, ?, ?, 0, ?, 0, ?)")) {
      ps.setLong(1, idGenerator.getAsLong());
      ps.setLong(2, tenantId);
      ps.setLong(3, billId);
      ps.setString(4, chargeType);
      ps.setString(5, "Initial draft bill for agreement " + agreementNo);
      ps.setBigDecimal(6, totalAmount);
      ps.setBigDecimal(7, totalAmount);
      ps.setBigDecimal(8, totalAmount);
      ps.setString(9, traceJson);
      ps.executeUpdate();
    }
  }

  private static long parsePositiveLong(String raw, String label) {
    if (raw == null || !raw.matches("[1-9][0-9]*")) {
      throw new IllegalArgumentException("Invalid " + label);
    }
    return Long.parseLong(raw);
  }

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
