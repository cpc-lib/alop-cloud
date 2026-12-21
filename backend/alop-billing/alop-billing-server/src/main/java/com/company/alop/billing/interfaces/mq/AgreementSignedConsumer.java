package com.company.alop.billing.interfaces.mq;

import com.company.alop.billing.infrastructure.persistence.mapper.BillingMapper;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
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
  private final SqlSessionFactory sqlSessionFactory;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;

  public AgreementSignedConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator) {
    this(
        dataSource,
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(BillingMapper.class),
            List.of("mapper/BillingMapper.xml")),
        inbox,
        internalContextProvider,
        idGenerator);
  }

  public AgreementSignedConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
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
      Connection txConn, long tenantId, long agreementId, String agreementNo, long customerId,
      String agreementType, Instant periodStart, Instant periodEnd, LocalDate dueDate,
      BigDecimal totalAmount, String eventId) {
    // Do NOT close SqlSession because DefaultSqlSession.close() closes the caller-owned txConn.
    SqlSession session = sqlSessionFactory.openSession(txConn);
    try {
      BillingMapper mapper = session.getMapper(BillingMapper.class);
      long billId = idGenerator.getAsLong();
      String billNo = "BILL-AG-" + agreementId;
      mapper.insertBill(
          billId, tenantId, billNo, agreementId, customerId,
          LocalDateTime.ofInstant(periodStart, ZoneOffset.UTC),
          LocalDateTime.ofInstant(periodEnd, ZoneOffset.UTC),
          totalAmount, totalAmount, dueDate);
      String chargeType = "LEASE".equals(agreementType) ? "RENT" : "CONTRACT_TOTAL";
      String traceJson = "{\"sourceEvent\":\"agreement.agreement.signed.v1\",\"eventId\":\""
          + escapeJson(eventId) + "\",\"agreementId\":" + agreementId
          + ",\"agreementNo\":\"" + escapeJson(agreementNo) + "\"}";
      mapper.insertBillItem(
          idGenerator.getAsLong(), tenantId, billId, chargeType,
          "Initial draft bill for agreement " + agreementNo,
          BigDecimal.ONE, totalAmount, totalAmount, BigDecimal.ZERO, totalAmount, 0L, traceJson);
    } finally {
      session.clearCache();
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
