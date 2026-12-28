package cc.ivera.alop.notification.interfaces.mq;

import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.notification.application.service.NotificationDispatchService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/**
 * Idempotent RabbitMQ consumer translating core business domain events
 * ({@code agreement.agreement.signed.v1}, {@code billing.bill.issued.v1},
 * {@code payment.payment.succeeded.v1}) into {@code alop_notification.notification_message}
 * rows inside a single local transaction guarded by {@link JdbcInboxDeduplicator} and
 * {@code uk_notification_message_dedup}.
 */
public class BusinessEventNotificationConsumer {

  public static final String AGREEMENT_SIGNED_EVENT = "agreement.agreement.signed.v1";
  public static final String BILL_ISSUED_EVENT = "billing.bill.issued.v1";
  public static final String PAYMENT_SUCCEEDED_EVENT = "payment.payment.succeeded.v1";
  public static final String WORK_ORDER_QUOTED_EVENT = "operations.work_order.quoted.v1";
  public static final String WORK_ORDER_COMPLETED_EVENT = "operations.work_order.completed.v1";
  public static final String INVOICE_ISSUED_EVENT = "invoice.invoice.issued.v1";
  public static final String INVOICE_RED_FLUSHED_EVENT = "invoice.invoice.red_flushed.v1";

  public static final String AGREEMENT_SIGNED_GROUP = "alop-notification.agreement-signed";
  public static final String BILL_ISSUED_GROUP = "alop-notification.bill-issued";
  public static final String PAYMENT_SUCCEEDED_GROUP = "alop-notification.payment-succeeded";
  public static final String WORK_ORDER_QUOTED_GROUP = "alop-notification.work-order-quoted";
  public static final String WORK_ORDER_COMPLETED_GROUP = "alop-notification.work-order-completed";
  public static final String INVOICE_ISSUED_GROUP = "alop-notification.invoice-issued";
  public static final String INVOICE_RED_FLUSHED_GROUP = "alop-notification.invoice-red-flushed";

  private static final Logger log = LoggerFactory.getLogger(BusinessEventNotificationConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final JdbcInboxDeduplicator inbox;
  private final NotificationDispatchService dispatchService;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;

  public BusinessEventNotificationConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      NotificationDispatchService dispatchService,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.dispatchService = Objects.requireNonNull(dispatchService, "dispatchService must not be null");
    this.internalContextProvider = Objects.requireNonNull(internalContextProvider, "internalContextProvider must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  @RabbitListener(
      queues = "${alop.notification.consumer.agreement-signed-queue:alop-notification.agreement-signed}",
      ackMode = "MANUAL")
  public void onAgreementSigned(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, AGREEMENT_SIGNED_EVENT);
  }

  @RabbitListener(
      queues = "${alop.notification.consumer.bill-issued-queue:alop-notification.bill-issued}",
      ackMode = "MANUAL")
  public void onBillIssued(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, BILL_ISSUED_EVENT);
  }

  @RabbitListener(
      queues = "${alop.notification.consumer.payment-succeeded-queue:alop-notification.payment-succeeded}",
      ackMode = "MANUAL")
  public void onPaymentSucceeded(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, PAYMENT_SUCCEEDED_EVENT);
  }

  @RabbitListener(
      queues = "${alop.notification.consumer.work-order-quoted-queue:alop-notification.work-order-quoted}",
      ackMode = "MANUAL")
  public void onWorkOrderQuoted(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, WORK_ORDER_QUOTED_EVENT);
  }

  @RabbitListener(
      queues = "${alop.notification.consumer.work-order-completed-queue:alop-notification.work-order-completed}",
      ackMode = "MANUAL")
  public void onWorkOrderCompleted(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, WORK_ORDER_COMPLETED_EVENT);
  }

  @RabbitListener(
      queues = "${alop.notification.consumer.invoice-issued-queue:alop-notification.invoice-issued}",
      ackMode = "MANUAL")
  public void onInvoiceIssued(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, INVOICE_ISSUED_EVENT);
  }

  @RabbitListener(
      queues = "${alop.notification.consumer.invoice-red-flushed-queue:alop-notification.invoice-red-flushed}",
      ackMode = "MANUAL")
  public void onInvoiceRedFlushed(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, INVOICE_RED_FLUSHED_EVENT);
  }

  private void handleDelivery(Message message, Channel channel, String expectedEventType) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      String payload = new String(message.getBody(), StandardCharsets.UTF_8);
      processPayload(payload, expectedEventType);
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed {} notification event: {}", expectedEventType, ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing {} notification event after transient failure: {}", expectedEventType, ex.getMessage());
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
      throw new IllegalArgumentException("Empty JSON event payload");
    }
    String eventType = root.path("eventType").asText("");
    if (expectedEventType != null && !expectedEventType.equals(eventType)) {
      throw new IllegalArgumentException("Unexpected eventType: " + eventType);
    }
    String eventId = root.path("eventId").asText("").trim();
    long tenantId = parsePositiveLong(root.path("tenantId").asText(""), "tenantId");
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    String traceId = truncate(root.path("traceId").asText(eventId), 64);
    JsonNode data = root.path("data");
    if (eventId.isBlank() || data == null || data.isMissingNode()) {
      throw new IllegalArgumentException("Missing eventId or data object");
    }

    SpecMapping mapping = resolveMapping(eventType, data);
    String dedupKey = truncate(eventType + ":" + eventId, 256);
    String safeEventId = truncate(eventId, 64);

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn,
            internalContextProvider.context(),
            "alop-notification",
            tenantId,
            mapping.consumerGroup(),
            safeEventId,
            aggregateVersion,
            txConn -> dispatchService.enqueueIdempotent(
                txConn,
                tenantId,
                "MSG-" + idGenerator.getAsLong(),
                mapping.category(),
                mapping.businessType(),
                mapping.businessId(),
                mapping.ruleCode(),
                eventType,
                "CUSTOMER",
                mapping.customerId(),
                safeEventId,
                traceId,
                dedupKey));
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

  private record SpecMapping(
      String consumerGroup, String category, String businessType, long businessId,
      Long customerId, String ruleCode) {}

  private static SpecMapping resolveMapping(String eventType, JsonNode data) {
    long customerId = data.path("customerId").asLong(0L);
    if (customerId <= 0) {
      throw new IllegalArgumentException("Missing positive customerId for " + eventType);
    }
    return switch (eventType) {
      case AGREEMENT_SIGNED_EVENT -> {
        long agreementId = data.path("agreementId").asLong(0L);
        if (agreementId <= 0) {
          throw new IllegalArgumentException("Missing positive agreementId");
        }
        yield new SpecMapping(
            AGREEMENT_SIGNED_GROUP, "AGREEMENT", "AGREEMENT", agreementId, customerId, "AGREEMENT_SIGNED");
      }
      case BILL_ISSUED_EVENT -> {
        long billId = data.path("billId").asLong(0L);
        if (billId <= 0) {
          throw new IllegalArgumentException("Missing positive billId");
        }
        yield new SpecMapping(
            BILL_ISSUED_GROUP, "BILLING", "BILL", billId, customerId, "BILL_ISSUED");
      }
      case PAYMENT_SUCCEEDED_EVENT -> {
        long paymentOrderId = data.path("paymentOrderId").asLong(0L);
        if (paymentOrderId <= 0) {
          throw new IllegalArgumentException("Missing positive paymentOrderId");
        }
        yield new SpecMapping(
            PAYMENT_SUCCEEDED_GROUP, "PAYMENT", "PAYMENT_ORDER", paymentOrderId, customerId, "PAYMENT_SUCCEEDED");
      }
      case WORK_ORDER_QUOTED_EVENT -> {
        long workOrderId = data.path("workOrderId").asLong(0L);
        if (workOrderId <= 0) {
          throw new IllegalArgumentException("Missing positive workOrderId");
        }
        yield new SpecMapping(
            WORK_ORDER_QUOTED_GROUP, "OPERATIONS", "WORK_ORDER", workOrderId, customerId, "WORK_ORDER_QUOTED");
      }
      case WORK_ORDER_COMPLETED_EVENT -> {
        long workOrderId = data.path("workOrderId").asLong(0L);
        if (workOrderId <= 0) {
          throw new IllegalArgumentException("Missing positive workOrderId");
        }
        yield new SpecMapping(
            WORK_ORDER_COMPLETED_GROUP, "OPERATIONS", "WORK_ORDER", workOrderId, customerId, "WORK_ORDER_COMPLETED");
      }
      case INVOICE_ISSUED_EVENT -> {
        long invoiceId = data.path("invoiceId").asLong(0L);
        if (invoiceId <= 0) {
          throw new IllegalArgumentException("Missing positive invoiceId");
        }
        yield new SpecMapping(
            INVOICE_ISSUED_GROUP, "INVOICE", "INVOICE", invoiceId, customerId, "INVOICE_ISSUED");
      }
      case INVOICE_RED_FLUSHED_EVENT -> {
        long invoiceId = data.path("invoiceId").asLong(0L);
        if (invoiceId <= 0) {
          throw new IllegalArgumentException("Missing positive invoiceId");
        }
        yield new SpecMapping(
            INVOICE_RED_FLUSHED_GROUP, "INVOICE", "INVOICE", invoiceId, customerId, "INVOICE_RED_FLUSHED");
      }
      default -> throw new IllegalArgumentException("Unsupported eventType: " + eventType);
    };
  }

  private static long parsePositiveLong(String raw, String fieldName) {
    if (raw == null || raw.isBlank()) {
      throw new IllegalArgumentException(fieldName + " is required");
    }
    try {
      long value = Long.parseLong(raw.trim());
      if (value <= 0) {
        throw new IllegalArgumentException(fieldName + " must be positive");
      }
      return value;
    } catch (NumberFormatException ex) {
      throw new IllegalArgumentException("Invalid numeric " + fieldName + ": " + raw, ex);
    }
  }

  private static String truncate(String value, int maxLen) {
    if (value == null) {
      return null;
    }
    return value.length() <= maxLen ? value : value.substring(0, maxLen);
  }
}
