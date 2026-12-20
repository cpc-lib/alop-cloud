package com.company.alop.ap.interfaces.mq;

import com.company.alop.ap.infrastructure.persistence.mapper.ApMapper;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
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
 * Idempotent RabbitMQ consumer (MyBatis-Plus + XML) translating {@code sales.commission.eligible.v1}
 * events into {@code alop_ap.payable} rows protected by {@link JdbcInboxDeduplicator}.
 */
public class SaleCommissionEligibleConsumer {

  public static final String CONSUMER_GROUP = "alop-ap.sale-commission";
  private static final Logger log = LoggerFactory.getLogger(SaleCommissionEligibleConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final SqlSessionFactory sqlSessionFactory;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public SaleCommissionEligibleConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock) {
    this(dataSource,
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(ApMapper.class),
            List.of("mapper/ApMapper.xml")),
        inbox, internalContextProvider, idGenerator, clock);
  }

  public SaleCommissionEligibleConsumer(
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

  @RabbitListener(queues = "${alop.ap.consumer.sale-commission-queue:alop-ap.sale-commission}", ackMode = "MANUAL")
  public void onMessage(Message message, Channel channel) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      processPayload(new String(message.getBody(), StandardCharsets.UTF_8));
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed sales.commission.eligible.v1 message: {}", ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing sales.commission.eligible.v1 message after failure: {}", ex.getMessage());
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
    if (root == null || !"sales.commission.eligible.v1".equals(root.path("eventType").asText())) {
      throw new IllegalArgumentException("Unsupported eventType");
    }
    String eventId = root.path("eventId").asText("");
    long tenantId = Long.parseLong(root.path("tenantId").asText("0"));
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    JsonNode data = root.path("data");
    long commissionId = data.path("commissionId").asLong(0L);
    long supplierId = data.path("beneficiarySupplierId").asLong(0L);
    String amountRaw = data.path("grossCommission").asText("");
    String currency = data.path("currency").asText("CNY").trim().toUpperCase(Locale.ROOT);
    if (eventId.isBlank() || tenantId <= 0 || commissionId <= 0 || supplierId <= 0 || amountRaw.isBlank()) {
      throw new IllegalArgumentException("Missing required sales.commission.eligible.v1 fields");
    }
    BigDecimal amount = new BigDecimal(amountRaw).setScale(2, RoundingMode.HALF_UP);
    if (amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("Commission amount must be positive");
    }
    Instant now = clock.instant();
    LocalDate dueDate = LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(30);
    LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn, internalContextProvider.context(), "alop-ap", tenantId, CONSUMER_GROUP,
            eventId, aggregateVersion, txConn -> {
              SqlSession txSession = sqlSessionFactory.openSession(txConn);
              txSession.getMapper(ApMapper.class).insertPayable(
                  idGenerator.getAsLong(), tenantId, "AP-COM-" + commissionId, supplierId,
                  "SALE_COMMISSION", commissionId, currency, amount, dueDate, nowUtc);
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
