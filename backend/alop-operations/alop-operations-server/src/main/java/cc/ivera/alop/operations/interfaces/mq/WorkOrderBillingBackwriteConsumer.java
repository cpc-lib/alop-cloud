package cc.ivera.alop.operations.interfaces.mq;

import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.operations.infrastructure.persistence.mapper.WorkOrderBillingDispatchMapper;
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
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/**
 * Idempotent RabbitMQ consumer back-writing generated {@code bill_id} and {@code ap_payable_id}
 * from {@code billing.work_order_bill.created.v1} and {@code ap.work_order_payable.created.v1}
 * into {@code alop_operations.work_order_charge}.
 */
public class WorkOrderBillingBackwriteConsumer {

  public static final String BILL_CREATED_EVENT = "billing.work_order_bill.created.v1";
  public static final String AP_PAYABLE_CREATED_EVENT = "ap.work_order_payable.created.v1";

  public static final String BILL_LINKED_GROUP = "alop-operations.work-order-bill-linked";
  public static final String AP_LINKED_GROUP = "alop-operations.work-order-ap-linked";

  private static final Logger log = LoggerFactory.getLogger(WorkOrderBillingBackwriteConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final SqlSessionFactory sqlSessionFactory;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final Clock clock;

  public WorkOrderBillingBackwriteConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      Clock clock) {
    this(
        dataSource,
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(WorkOrderBillingDispatchMapper.class),
            List.of("mapper/WorkOrderBillingDispatchMapper.xml")),
        inbox,
        internalContextProvider,
        clock);
  }

  public WorkOrderBillingBackwriteConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.internalContextProvider = Objects.requireNonNull(internalContextProvider, "internalContextProvider must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @RabbitListener(
      queues = "${alop.operations.consumer.work-order-bill-linked-queue:alop-operations.work-order-bill-linked}",
      ackMode = "MANUAL")
  public void onWorkOrderBillCreated(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, BILL_CREATED_EVENT);
  }

  @RabbitListener(
      queues = "${alop.operations.consumer.work-order-ap-linked-queue:alop-operations.work-order-ap-linked}",
      ackMode = "MANUAL")
  public void onWorkOrderApPayableCreated(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, AP_PAYABLE_CREATED_EVENT);
  }

  private void handleDelivery(Message message, Channel channel, String expectedEventType) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      processPayload(new String(message.getBody(), StandardCharsets.UTF_8), expectedEventType);
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed {} event: {}", expectedEventType, ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing {} event after failure: {}", expectedEventType, ex.getMessage());
      channel.basicNack(tag, false, true);
    }
  }

  public boolean processPayload(String payloadJson, String expectedEventType) throws SQLException {
    JsonNode root;
    try {
      root = MAPPER.readTree(payloadJson);
    } catch (Exception ex) {
      throw new IllegalArgumentException("Invalid JSON event payload", ex);
    }
    if (root == null) {
      throw new IllegalArgumentException("Empty JSON payload");
    }
    String eventType = root.path("eventType").asText("");
    if (expectedEventType != null && !expectedEventType.equals(eventType)) {
      throw new IllegalArgumentException("Unexpected eventType: " + eventType);
    }
    String eventId = root.path("eventId").asText("").trim();
    long tenantId = parsePositiveLong(root.path("tenantId").asText(""), "tenantId");
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    JsonNode data = root.path("data");
    long workOrderId = data.path("workOrderId").asLong(0L);
    if (eventId.isBlank() || workOrderId <= 0) {
      throw new IllegalArgumentException("Missing eventId or workOrderId");
    }

    String group;
    long refId;
    if (BILL_CREATED_EVENT.equals(eventType)) {
      group = BILL_LINKED_GROUP;
      refId = data.path("billId").asLong(0L);
    } else if (AP_PAYABLE_CREATED_EVENT.equals(eventType)) {
      group = AP_LINKED_GROUP;
      refId = data.path("payableId").asLong(0L);
    } else {
      throw new IllegalArgumentException("Unsupported eventType: " + eventType);
    }
    if (refId <= 0) {
      throw new IllegalArgumentException("Missing positive billId/payableId");
    }
    LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn,
            internalContextProvider.context(),
            "alop-operations",
            tenantId,
            group,
            eventId,
            aggregateVersion,
            txConn -> {
              // Do NOT close SqlSession because DefaultSqlSession.close() closes caller-owned txConn.
              SqlSession session = sqlSessionFactory.openSession(txConn);
              try {
                WorkOrderBillingDispatchMapper mapper = session.getMapper(WorkOrderBillingDispatchMapper.class);
                if (BILL_CREATED_EVENT.equals(eventType)) {
                  mapper.linkChargeBillId(tenantId, workOrderId, refId, nowUtc);
                } else {
                  mapper.linkChargeApPayableId(tenantId, workOrderId, refId, nowUtc);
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
}
