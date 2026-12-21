package com.company.alop.finance.interfaces.mq;

import com.company.alop.finance.infrastructure.persistence.mapper.FinanceMapper;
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
import java.time.Clock;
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
 * Idempotent RabbitMQ consumer translating {@code billing.bill.issued.v1} events
 * into {@code alop_finance.receivable} rows inside a single local transaction guarded
 * by {@link JdbcInboxDeduplicator} and {@code uk_recv_bill_charge}.
 */
public class BillIssuedConsumer {

  public static final String CONSUMER_GROUP = "alop-finance.bill-issued";
  private static final Logger log = LoggerFactory.getLogger(BillIssuedConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final SqlSessionFactory sqlSessionFactory;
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
    this(
        dataSource,
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(FinanceMapper.class),
            List.of("mapper/FinanceMapper.xml")),
        inbox,
        internalContextProvider,
        idGenerator,
        clock);
  }

  public BillIssuedConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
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
    LocalDateTime nowDt = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);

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
                txConn, tenantId, billId, agreementId, customerId, chargeType, dueDate, payableAmount, nowDt));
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
      Connection txConn, long tenantId, long billId, long agreementId, long customerId,
      String chargeType, LocalDate dueDate, BigDecimal payableAmount, LocalDateTime nowDt) {
    String receivableNo = "RECV-B-" + billId + "-" + chargeType;
    if (receivableNo.length() > 64) {
      receivableNo = receivableNo.substring(0, 64);
    }
    // Do NOT close SqlSession because DefaultSqlSession.close() closes the caller-owned txConn.
    SqlSession session = sqlSessionFactory.openSession(txConn);
    try {
      session.getMapper(FinanceMapper.class).insertReceivable(
          idGenerator.getAsLong(), tenantId, receivableNo, customerId, agreementId,
          billId, chargeType, dueDate, payableAmount, nowDt);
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
}
