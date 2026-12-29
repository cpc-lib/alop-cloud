package cc.ivera.alop.ap.interfaces.mq;

import cc.ivera.alop.ap.infrastructure.persistence.mapper.ApMapper;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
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
 * Idempotent RabbitMQ consumer translating {@code owner-settlement.statement.approved.v1}
 * events into {@code alop_ap.payable} rows ({@code source_type='OWNER_SETTLEMENT'})
 * protected by {@link JdbcInboxDeduplicator} and source-key deduplication (ADR-022).
 */
public class OwnerSettlementBatchApprovedConsumer {

  public static final String EVENT_TYPE = "owner-settlement.statement.approved.v1";
  public static final String CONSUMER_GROUP = "alop-ap.owner-settlement-approved";
  public static final String SOURCE_TYPE = "OWNER_SETTLEMENT";

  private static final Logger log = LoggerFactory.getLogger(OwnerSettlementBatchApprovedConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final SqlSessionFactory sqlSessionFactory;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public OwnerSettlementBatchApprovedConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock) {
    this(
        dataSource,
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(ApMapper.class),
            List.of("mapper/ApMapper.xml")),
        inbox,
        internalContextProvider,
        idGenerator,
        clock);
  }

  public OwnerSettlementBatchApprovedConsumer(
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

  @RabbitListener(
      queues = "${alop.ap.consumer.owner-settlement-approved-queue:alop-ap.owner-settlement-approved}",
      ackMode = "MANUAL")
  public void onMessage(Message message, Channel channel) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      processPayload(new String(message.getBody(), StandardCharsets.UTF_8));
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed {} message: {}", EVENT_TYPE, ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing {} message after failure: {}", EVENT_TYPE, ex.getMessage());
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
    if (root == null || !EVENT_TYPE.equals(root.path("eventType").asText())) {
      throw new IllegalArgumentException("Unsupported eventType");
    }
    String eventId = root.path("eventId").asText("").trim();
    long tenantId = parsePositiveLong(root.path("tenantId").asText(""), "tenantId");
    long aggregateVersion = root.path("aggregateVersion").asLong(1L);
    JsonNode data = root.path("data");
    long batchId = data.path("settlementBatchId").asLong(0L);
    long ownerId = data.path("ownerId").asLong(0L);
    String amountRaw = data.path("payableAmount").asText("").trim();
    String currency = data.path("currency").asText("CNY").trim().toUpperCase(Locale.ROOT);
    if (currency.isBlank()) {
      currency = "CNY";
    }
    if (eventId.isBlank() || batchId <= 0 || ownerId <= 0 || amountRaw.isBlank()) {
      throw new IllegalArgumentException("Missing required owner-settlement.statement.approved.v1 fields");
    }
    BigDecimal amount = new BigDecimal(amountRaw).setScale(2, RoundingMode.HALF_UP);
    if (amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("payableAmount must be positive");
    }
    Instant now = clock.instant();
    String dueDateRaw = data.path("dueDate").asText("").trim();
    LocalDate dueDate = dueDateRaw.isBlank()
        ? LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(15)
        : LocalDate.parse(dueDateRaw);
    LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
    String resolvedCurrency = currency;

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
              try {
                ApMapper mapper = txSession.getMapper(ApMapper.class);
                if (mapper.existsPayableBySource(tenantId, SOURCE_TYPE, batchId) != null) {
                  return;
                }
                mapper.insertPayable(
                    idGenerator.getAsLong(), tenantId, "AP-OSB-" + batchId, ownerId,
                    SOURCE_TYPE, batchId, resolvedCurrency, amount, dueDate, nowUtc);
              } finally {
                txSession.clearCache();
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

  private static long parsePositiveLong(String raw, String field) {
    if (raw == null || raw.isBlank()) {
      throw new IllegalArgumentException(field + " is required");
    }
    try {
      long v = Long.parseLong(raw.trim());
      if (v <= 0) {
        throw new IllegalArgumentException(field + " must be positive");
      }
      return v;
    } catch (NumberFormatException ex) {
      throw new IllegalArgumentException("Invalid " + field + ": " + raw, ex);
    }
  }
}
