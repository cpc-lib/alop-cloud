package cc.ivera.alop.ap.interfaces.mq;

import cc.ivera.alop.ap.application.service.ApPayableService;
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
 * Idempotent RabbitMQ consumer handling {@code payment.withdraw.succeeded.v1} from
 * {@code alop-payment}: settles the AP {@code payment_request} ({@code EXECUTED}), updates all
 * batched {@code payable} items ({@code PAID} / {@code PARTIAL}), records {@code payout_order}
 * receipt, and enqueues {@code ap.payout.completed.v1} for {@code OWNER_SETTLEMENT} payables.
 */
public class WithdrawSucceededConsumer {

  public static final String EVENT_TYPE = "payment.withdraw.succeeded.v1";
  public static final String CONSUMER_GROUP = "alop-ap.withdraw-succeeded";

  private static final Logger log = LoggerFactory.getLogger(WithdrawSucceededConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final SqlSessionFactory standaloneSqlSessionFactory;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final ApPayableService apPayableService;

  public WithdrawSucceededConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      ApPayableService apPayableService) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.standaloneSqlSessionFactory = MybatisSqlSessionFactoryHelper.build(
        dataSource, List.of(ApMapper.class), List.of("mapper/ApMapper.xml"));
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.internalContextProvider = Objects.requireNonNull(internalContextProvider, "internalContextProvider must not be null");
    this.apPayableService = Objects.requireNonNull(apPayableService, "apPayableService must not be null");
  }

  @RabbitListener(
      queues = "${alop.ap.consumer.withdraw-succeeded-queue:alop-ap.withdraw-succeeded}",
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
    long paymentRequestId = data.path("sourceId").asLong(0L);
    String withdrawNo = data.path("withdrawNo").asText("").trim();
    String channel = data.path("channel").asText("BANK_FALLBACK").trim().toUpperCase(Locale.ROOT);
    String providerBillNo = data.path("providerBillNo").asText("").trim();
    String currency = data.path("currency").asText("CNY").trim().toUpperCase(Locale.ROOT);
    String amountRaw = data.path("amount").asText("0.00").trim();
    if (eventId.isBlank() || paymentRequestId <= 0) {
      throw new IllegalArgumentException("Missing required payment.withdraw.succeeded.v1 fields");
    }
    if (!"TECHNICIAN_COMMISSION".equals(sourceType) && !"OWNER_SETTLEMENT".equals(sourceType)) {
      return false;
    }
    BigDecimal amount = amountRaw.isBlank()
        ? BigDecimal.ZERO : new BigDecimal(amountRaw).setScale(2, RoundingMode.HALF_UP);

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn, internalContextProvider.context(), "alop-ap", tenantId, CONSUMER_GROUP,
            eventId, aggregateVersion, txConn -> {
              SqlSession txSession = standaloneSqlSessionFactory.openSession(txConn);
              try {
                apPayableService.settlePaymentRequestFromWithdraw(
                    txConn, txSession.getMapper(ApMapper.class),
                    tenantId, paymentRequestId, withdrawNo, channel, providerBillNo, amount, currency);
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
