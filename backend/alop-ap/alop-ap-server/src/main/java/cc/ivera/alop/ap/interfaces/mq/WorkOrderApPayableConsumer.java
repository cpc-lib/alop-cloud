package cc.ivera.alop.ap.interfaces.mq;

import cc.ivera.alop.ap.infrastructure.persistence.mapper.ApMapper;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.framework.outbox.OutboxEvent;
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
 * Idempotent RabbitMQ consumer translating {@code operations.work_order.ap_payable_requested.v1}
 * events into {@code alop_ap.payable} rows ({@code source_type='WORK_ORDER_DISPATCH'})
 * protected by {@link JdbcInboxDeduplicator} and {@code uk_payable_source}, and optionally
 * emitting {@code ap.work_order_payable.created.v1} via Outbox for back-write to operations.
 */
public class WorkOrderApPayableConsumer {

  public static final String EVENT_TYPE = "operations.work_order.ap_payable_requested.v1";
  public static final String CREATED_EVENT_TYPE = "ap.work_order_payable.created.v1";
  public static final String CONSUMER_GROUP = "alop-ap.work-order-ap-payable";
  public static final String SOURCE_TYPE = "WORK_ORDER_DISPATCH";

  private static final Logger log = LoggerFactory.getLogger(WorkOrderApPayableConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final SqlSessionFactory sqlSessionFactory;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;

  public WorkOrderApPayableConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock) {
    this(dataSource, inbox, internalContextProvider, idGenerator, clock, null);
  }

  public WorkOrderApPayableConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore) {
    this(
        dataSource,
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(ApMapper.class),
            List.of("mapper/ApMapper.xml")),
        inbox,
        internalContextProvider,
        idGenerator,
        clock,
        outboxStore);
  }

  public WorkOrderApPayableConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock) {
    this(dataSource, sqlSessionFactory, inbox, internalContextProvider, idGenerator, clock, null);
  }

  public WorkOrderApPayableConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.internalContextProvider = Objects.requireNonNull(internalContextProvider, "internalContextProvider must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.outboxStore = outboxStore;
  }

  @RabbitListener(
      queues = "${alop.ap.consumer.work-order-ap-payable-queue:alop-ap.work-order-ap-payable}",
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
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    JsonNode data = root.path("data");
    long workOrderId = data.path("workOrderId").asLong(0L);
    long dispatchId = data.path("dispatchId").asLong(0L);
    long supplierId = data.path("supplierId").asLong(0L);
    String amountRaw = data.path("vendorSettleAmount").asText("0.00").trim();
    String currency = data.path("currency").asText("CNY").trim().toUpperCase(Locale.ROOT);
    if (eventId.isBlank() || dispatchId <= 0) {
      throw new IllegalArgumentException("Missing required operations.work_order.ap_payable_requested.v1 fields");
    }
    BigDecimal amount = new BigDecimal(amountRaw).setScale(2, RoundingMode.HALF_UP);
    Instant now = clock.instant();
    LocalDate dueDate = LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(15);
    LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn,
            internalContextProvider.context(),
            "alop-ap",
            tenantId,
            CONSUMER_GROUP,
            eventId,
            aggregateVersion,
            txConn -> {
              if (supplierId <= 0 || amount.compareTo(BigDecimal.ZERO) <= 0) {
                return;
              }
              // Do NOT close SqlSession because DefaultSqlSession.close() closes caller-owned txConn.
              SqlSession txSession = sqlSessionFactory.openSession(txConn);
              try {
                ApMapper mapper = txSession.getMapper(ApMapper.class);
                if (mapper.existsPayableBySource(tenantId, SOURCE_TYPE, dispatchId) != null) {
                  return;
                }
                long payableId = idGenerator.getAsLong();
                String payableNo = "AP-WO-" + dispatchId;
                mapper.insertPayable(
                    payableId, tenantId, payableNo, supplierId,
                    SOURCE_TYPE, dispatchId, currency, amount, dueDate, nowUtc);
                if (outboxStore != null && workOrderId > 0) {
                  String outEventId = "evt-" + idGenerator.getAsLong();
                  String outPayload = "{\"eventId\":\"" + outEventId
                      + "\",\"eventType\":\"" + CREATED_EVENT_TYPE
                      + "\",\"eventVersion\":\"1.0\""
                      + ",\"aggregateType\":\"Payable\""
                      + ",\"aggregateId\":\"" + payableId + "\""
                      + ",\"aggregateVersion\":0"
                      + ",\"tenantId\":\"" + tenantId + "\""
                      + ",\"traceId\":\"" + outEventId + "\""
                      + ",\"occurredAt\":\"" + now + "\""
                      + ",\"data\":{\"workOrderId\":" + workOrderId
                      + ",\"dispatchId\":" + dispatchId
                      + ",\"payableId\":" + payableId
                      + ",\"payableNo\":\"" + payableNo + "\""
                      + ",\"supplierId\":" + supplierId
                      + ",\"amount\":\"" + amount.toPlainString() + "\"}}";
                  OutboxEvent evt = new OutboxEvent(
                      idGenerator.getAsLong(), tenantId, outEventId, "Payable",
                      Long.toString(payableId), 0L, CREATED_EVENT_TYPE, "1.0", outPayload);
                  outboxStore.enqueue(txConn, internalContextProvider.context(), "alop-ap", evt);
                }
              } finally {
                txSession.clearCache();
              }
            });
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

  private static long parsePositiveLong(String raw, String label) {
    if (raw == null || !raw.matches("[1-9][0-9]*")) {
      throw new IllegalArgumentException("Invalid " + label);
    }
    return Long.parseLong(raw);
  }
}
