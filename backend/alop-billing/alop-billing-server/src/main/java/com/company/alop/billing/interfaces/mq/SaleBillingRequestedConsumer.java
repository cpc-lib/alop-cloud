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
import java.time.LocalDate;
import java.time.LocalDateTime;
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
 * Idempotent RabbitMQ consumer translating {@code sales.billing.requested.v1} events
 * into {@code DRAFT} {@code bill} rows tagged with {@code source_type='SALE'}, {@code milestone_id},
 * and {@code escrow_account_id}.
 */
public class SaleBillingRequestedConsumer {

  public static final String CONSUMER_GROUP = "alop-billing.sale-billing";
  private static final Logger log = LoggerFactory.getLogger(SaleBillingRequestedConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final SqlSessionFactory sqlSessionFactory;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;

  public SaleBillingRequestedConsumer(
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

  public SaleBillingRequestedConsumer(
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
    LocalDateTime periodStart = dueDate.atStartOfDay();

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn, internalContextProvider.context(), "alop-billing", tenantId, CONSUMER_GROUP,
            eventId, aggregateVersion, txConn -> {
              // Do NOT close SqlSession because DefaultSqlSession.close() closes the caller-owned txConn.
              SqlSession session = sqlSessionFactory.openSession(txConn);
              try {
                BillingMapper mapper = session.getMapper(BillingMapper.class);
                long billId = idGenerator.getAsLong();
                mapper.insertSaleBill(
                    billId, tenantId, "SBILL-" + milestoneId, contractId, customerId,
                    periodStart, periodStart, amount, amount, dueDate,
                    milestoneId, escrowAccountId > 0 ? escrowAccountId : null);
                mapper.insertBillItem(
                    idGenerator.getAsLong(), tenantId, billId, milestoneType,
                    "Presale milestone " + milestoneType,
                    BigDecimal.ONE, amount, amount, BigDecimal.ZERO, amount, milestoneId,
                    "{\"eventId\":\"" + eventId + "\",\"sourceType\":\"SALE\"}");
              } finally {
                session.clearCache();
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
