package cc.ivera.alop.ownersettlement.interfaces.mq;

import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.mapper.OwnerSettlementMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/**
 * Idempotent RabbitMQ consumer handling {@code ap.payout.completed.v1} events:
 * when {@code sourceType == 'OWNER_SETTLEMENT'}, transitions {@code owner_settlement_batch}
 * from {@code APPROVED} to {@code SETTLED} via optimistic CAS inside an Inbox transaction.
 */
public class ApPayoutCompletedConsumer {

  public static final String EVENT_TYPE = "ap.payout.completed.v1";
  public static final String CONSUMER_GROUP = "alop-owner-settlement.ap-payout-completed";

  private static final Logger log = LoggerFactory.getLogger(ApPayoutCompletedConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final SqlSessionFactory standaloneSqlSessionFactory;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final Clock clock;

  public ApPayoutCompletedConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.standaloneSqlSessionFactory = MybatisSqlSessionFactoryHelper.build(
        dataSource, List.of(OwnerSettlementMapper.class), List.of("mapper/OwnerSettlementMapper.xml"));
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.internalContextProvider = Objects.requireNonNull(internalContextProvider, "internalContextProvider must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @RabbitListener(
      queues = "${alop.owner-settlement.consumer.ap-payout-completed-queue:alop-owner-settlement.ap-payout-completed}",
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
    String sourceType = data.path("sourceType").asText("").trim().toUpperCase(Locale.ROOT);
    long batchId = data.path("sourceId").asLong(0L);
    if (eventId.isBlank() || batchId <= 0) {
      throw new IllegalArgumentException("Missing required ap.payout.completed.v1 fields");
    }
    if (!"OWNER_SETTLEMENT".equals(sourceType)) {
      return false;
    }
    LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn, internalContextProvider.context(), "alop-owner-settlement", tenantId, CONSUMER_GROUP,
            eventId, aggregateVersion, txConn -> {
              SqlSession txSession = standaloneSqlSessionFactory.openSession(txConn);
              try {
                txSession.getMapper(OwnerSettlementMapper.class).markBatchSettledCas(tenantId, batchId, nowUtc);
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
