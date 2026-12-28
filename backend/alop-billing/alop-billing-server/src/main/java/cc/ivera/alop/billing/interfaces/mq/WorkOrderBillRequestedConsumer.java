package cc.ivera.alop.billing.interfaces.mq;

import cc.ivera.alop.billing.infrastructure.persistence.mapper.BillingMapper;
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
 * Idempotent RabbitMQ consumer translating {@code operations.work_order.bill_requested.v1}
 * events into immediately {@code ISSUED} repair {@code bill} + {@code bill_item}
 * ({@code charge_type='REPAIR'}) inside a single JDBC transaction guarded by
 * {@link JdbcInboxDeduplicator} and {@code uk_bill}, emitting
 * {@code billing.work_order_bill.created.v1} (for {@code alop-operations} back-write) and
 * {@code billing.bill.issued.v1} (when linked to an agreement, for {@code alop-finance}
 * receivable creation and {@code alop-notification} alert).
 */
public class WorkOrderBillRequestedConsumer {

  public static final String EVENT_TYPE = "operations.work_order.bill_requested.v1";
  public static final String CREATED_EVENT_TYPE = "billing.work_order_bill.created.v1";
  public static final String BILL_ISSUED_EVENT_TYPE = "billing.bill.issued.v1";
  public static final String CONSUMER_GROUP = "alop-billing.work-order-bill-requested";

  private static final Logger log = LoggerFactory.getLogger(WorkOrderBillRequestedConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final SqlSessionFactory sqlSessionFactory;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;

  public WorkOrderBillRequestedConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock) {
    this(dataSource, inbox, internalContextProvider, idGenerator, clock, null);
  }

  public WorkOrderBillRequestedConsumer(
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
            List.of(BillingMapper.class),
            List.of("mapper/BillingMapper.xml")),
        inbox,
        internalContextProvider,
        idGenerator,
        clock,
        outboxStore);
  }

  public WorkOrderBillRequestedConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock) {
    this(dataSource, sqlSessionFactory, inbox, internalContextProvider, idGenerator, clock, null);
  }

  public WorkOrderBillRequestedConsumer(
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
      queues = "${alop.billing.consumer.work-order-bill-queue:alop-billing.work-order-bill-requested}",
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
      log.warn("Requeueing {} message after transient failure: {}", EVENT_TYPE, ex.getMessage());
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
    long customerId = data.path("customerId").asLong(0L);
    long agreementId = data.path("agreementId").asLong(0L);
    String workOrderNo = data.path("workOrderNo").asText("WO-" + workOrderId).trim();
    String payerType = data.path("payerType").asText("TENANT").trim().toUpperCase();
    String amountRaw = data.path("totalAmount").asText("").trim();
    if (eventId.isBlank() || workOrderId <= 0 || amountRaw.isBlank()) {
      throw new IllegalArgumentException("Missing required operations.work_order.bill_requested.v1 fields");
    }
    BigDecimal amount = new BigDecimal(amountRaw).setScale(2, RoundingMode.HALF_UP);
    Instant now = clock.instant();
    LocalDateTime periodStart = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
    LocalDate dueDate = LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(7);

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
            txConn -> {
              if (customerId <= 0 || amount.compareTo(BigDecimal.ZERO) <= 0) {
                return;
              }
              // Do NOT close SqlSession because DefaultSqlSession.close() closes caller-owned txConn.
              SqlSession session = sqlSessionFactory.openSession(txConn);
              try {
                BillingMapper mapper = session.getMapper(BillingMapper.class);
                String billNo = "BILL-WO-" + workOrderId;
                if (mapper.existsBillByNo(tenantId, billNo) != null) {
                  return;
                }
                long billId = idGenerator.getAsLong();
                mapper.insertBill(
                    billId, tenantId, billNo, agreementId, customerId,
                    periodStart, periodStart, amount, amount, dueDate);
                String traceJson = "{\"sourceEvent\":\"" + EVENT_TYPE
                    + "\",\"eventId\":\"" + escapeJson(eventId)
                    + "\",\"workOrderId\":" + workOrderId
                    + ",\"workOrderNo\":\"" + escapeJson(workOrderNo)
                    + "\",\"payerType\":\"" + escapeJson(payerType) + "\"}";
                mapper.insertBillItem(
                    idGenerator.getAsLong(), tenantId, billId, "REPAIR",
                    "维修工单费用 (" + workOrderNo + ")",
                    BigDecimal.ONE, amount, amount, BigDecimal.ZERO, amount, 0L, traceJson);
                mapper.issueBill(tenantId, billId, 0, periodStart);
                if (outboxStore != null) {
                  String outEventId = "evt-" + idGenerator.getAsLong();
                  String outPayload = "{\"eventId\":\"" + outEventId
                      + "\",\"eventType\":\"" + CREATED_EVENT_TYPE
                      + "\",\"eventVersion\":\"1.0\""
                      + ",\"aggregateType\":\"Bill\""
                      + ",\"aggregateId\":\"" + billId + "\""
                      + ",\"aggregateVersion\":1"
                      + ",\"tenantId\":\"" + tenantId + "\""
                      + ",\"traceId\":\"" + outEventId + "\""
                      + ",\"occurredAt\":\"" + now + "\""
                      + ",\"data\":{\"workOrderId\":" + workOrderId
                      + ",\"billId\":" + billId
                      + ",\"billNo\":\"" + escapeJson(billNo) + "\""
                      + ",\"customerId\":" + customerId
                      + ",\"amount\":\"" + amount.toPlainString() + "\"}}";
                  OutboxEvent evt = new OutboxEvent(
                      idGenerator.getAsLong(), tenantId, outEventId, "Bill",
                      Long.toString(billId), 1L, CREATED_EVENT_TYPE, "1.0", outPayload);
                  outboxStore.enqueue(txConn, internalContextProvider.context(), "alop-billing", evt);

                  if (agreementId > 0) {
                    String issuedEventId = "evt-" + idGenerator.getAsLong();
                    String issuedPayload = "{\"eventId\":\"" + issuedEventId
                        + "\",\"eventType\":\"" + BILL_ISSUED_EVENT_TYPE
                        + "\",\"eventVersion\":\"1.0\""
                        + ",\"aggregateType\":\"Bill\""
                        + ",\"aggregateId\":\"" + billId + "\""
                        + ",\"aggregateVersion\":1"
                        + ",\"tenantId\":\"" + tenantId + "\""
                        + ",\"traceId\":\"" + issuedEventId + "\""
                        + ",\"occurredAt\":\"" + now + "\""
                        + ",\"data\":{\"billId\":" + billId
                        + ",\"billNo\":\"" + escapeJson(billNo) + "\""
                        + ",\"agreementId\":" + agreementId
                        + ",\"customerId\":" + customerId
                        + ",\"chargeType\":\"REPAIR\""
                        + ",\"dueDate\":\"" + dueDate + "\""
                        + ",\"payableAmount\":\"" + amount.toPlainString() + "\""
                        + ",\"currency\":\"CNY\"}}";
                    OutboxEvent issuedEvt = new OutboxEvent(
                        idGenerator.getAsLong(), tenantId, issuedEventId, "Bill",
                        Long.toString(billId), 1L, BILL_ISSUED_EVENT_TYPE, "1.0", issuedPayload);
                    outboxStore.enqueue(txConn, internalContextProvider.context(), "alop-billing", issuedEvt);
                  }
                }
              } finally {
                session.clearCache();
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

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
