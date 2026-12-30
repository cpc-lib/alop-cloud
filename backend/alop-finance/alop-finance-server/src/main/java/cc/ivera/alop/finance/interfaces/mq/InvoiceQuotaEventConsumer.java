package cc.ivera.alop.finance.interfaces.mq;

import cc.ivera.alop.finance.infrastructure.persistence.entity.InvoiceQuotaReservationRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.PaymentAllocationRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.mapper.FinanceMapper;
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
 * Idempotent RabbitMQ consumer syncing invoice lifecycle events
 * ({@code invoice.application.submitted.v1}, {@code invoice.invoice.issued.v1},
 * {@code invoice.invoice.red_flushed.v1}) into {@code alop_finance.invoice_quota_reservation}
 * so the same {@code payment_allocation} cannot be double-invoiced and red-flushing releases quota.
 */
public class InvoiceQuotaEventConsumer {

  public static final String EVENT_APP_SUBMITTED = "invoice.application.submitted.v1";
  public static final String EVENT_INVOICE_ISSUED = "invoice.invoice.issued.v1";
  public static final String EVENT_INVOICE_RED_FLUSHED = "invoice.invoice.red_flushed.v1";

  public static final String GROUP_APP_SUBMITTED = "alop-finance.invoice-app-submitted";
  public static final String GROUP_INVOICE_ISSUED = "alop-finance.invoice-issued";
  public static final String GROUP_INVOICE_RED_FLUSHED = "alop-finance.invoice-red-flushed";

  private static final Logger log = LoggerFactory.getLogger(InvoiceQuotaEventConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final SqlSessionFactory sqlSessionFactory;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public InvoiceQuotaEventConsumer(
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

  public InvoiceQuotaEventConsumer(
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
      queues = "${alop.finance.consumer.invoice-app-submitted-queue:alop-finance.invoice-app-submitted}",
      ackMode = "MANUAL")
  public void onApplicationSubmitted(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, EVENT_APP_SUBMITTED);
  }

  @RabbitListener(
      queues = "${alop.finance.consumer.invoice-issued-queue:alop-finance.invoice-issued}",
      ackMode = "MANUAL")
  public void onInvoiceIssued(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, EVENT_INVOICE_ISSUED);
  }

  @RabbitListener(
      queues = "${alop.finance.consumer.invoice-red-flushed-queue:alop-finance.invoice-red-flushed}",
      ackMode = "MANUAL")
  public void onInvoiceRedFlushed(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, EVENT_INVOICE_RED_FLUSHED);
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
      log.warn("Requeueing {} event after transient failure: {}", expectedEventType, ex.getMessage());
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
    long applicationId = data.path("applicationId").asLong(0L);
    long allocationId = data.path("allocationId").asLong(0L);
    String amountRaw = data.hasNonNull("amount")
        ? data.path("amount").asText("0.00")
        : data.path("requestedAmount").asText("0.00");
    if (eventId.isBlank() || applicationId <= 0) {
      throw new IllegalArgumentException("Missing eventId or applicationId");
    }
    BigDecimal amount = new BigDecimal(amountRaw.trim()).setScale(2, RoundingMode.HALF_UP);
    String group = switch (eventType) {
      case EVENT_APP_SUBMITTED -> GROUP_APP_SUBMITTED;
      case EVENT_INVOICE_ISSUED -> GROUP_INVOICE_ISSUED;
      case EVENT_INVOICE_RED_FLUSHED -> GROUP_INVOICE_RED_FLUSHED;
      default -> throw new IllegalArgumentException("Unsupported eventType: " + eventType);
    };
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
            "alop-finance",
            tenantId,
            group,
            eventId,
            aggregateVersion,
            txConn -> applyQuotaTransition(txConn, eventType, tenantId, applicationId, allocationId, amount, nowUtc));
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

  private void applyQuotaTransition(
      Connection txConn,
      String eventType,
      long tenantId,
      long applicationId,
      long allocationId,
      BigDecimal amount,
      LocalDateTime nowUtc) {
    // Do NOT close SqlSession because DefaultSqlSession.close() closes caller-owned txConn.
    SqlSession session = sqlSessionFactory.openSession(txConn);
    try {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      InvoiceQuotaReservationRowEntity existing = mapper.findInvoiceQuotaReservationByAppId(tenantId, applicationId);
      switch (eventType) {
        case EVENT_APP_SUBMITTED -> {
          if (existing == null && allocationId > 0 && amount.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal capped = capToAvailableQuota(mapper, tenantId, allocationId, amount);
            if (capped.compareTo(BigDecimal.ZERO) > 0) {
              PaymentAllocationRowEntity alloc = mapper.findPaymentAllocation(tenantId, allocationId);
              if (alloc == null || mapper.reserveAllocationInvoiceQuota(tenantId, allocationId, capped) == 1) {
                mapper.insertInvoiceQuotaReservationWithStatus(
                    idGenerator.getAsLong(), tenantId, allocationId, applicationId, capped, "RESERVED", nowUtc);
              } else {
                throw new IllegalStateException("Concurrent invoice quota conflict for allocation " + allocationId);
              }
            }
          }
        }
        case EVENT_INVOICE_ISSUED -> {
          if (existing != null) {
            if ("RESERVED".equals(existing.getStatus())) {
              int ver = existing.getVersion() == null ? 0 : existing.getVersion();
              if (mapper.updateInvoiceQuotaReservationStatus(
                  tenantId, applicationId, "RESERVED", ver, "COMMITTED", nowUtc) != 1) {
                throw new IllegalStateException("Concurrent invoice quota transition conflict for app " + applicationId);
              }
            }
          } else if (allocationId > 0 && amount.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal capped = capToAvailableQuota(mapper, tenantId, allocationId, amount);
            if (capped.compareTo(BigDecimal.ZERO) > 0) {
              PaymentAllocationRowEntity alloc = mapper.findPaymentAllocation(tenantId, allocationId);
              if (alloc == null || mapper.reserveAllocationInvoiceQuota(tenantId, allocationId, capped) == 1) {
                mapper.insertInvoiceQuotaReservationWithStatus(
                    idGenerator.getAsLong(), tenantId, allocationId, applicationId, capped, "COMMITTED", nowUtc);
              } else {
                throw new IllegalStateException("Concurrent invoice quota conflict for allocation " + allocationId);
              }
            }
          }
        }
        case EVENT_INVOICE_RED_FLUSHED -> {
          if (existing != null
              && ("RESERVED".equals(existing.getStatus()) || "COMMITTED".equals(existing.getStatus()))) {
            int ver = existing.getVersion() == null ? 0 : existing.getVersion();
            int updated = mapper.updateInvoiceQuotaReservationStatus(
                tenantId, applicationId, existing.getStatus(), ver, "RELEASED", nowUtc);
            if (updated == 1 && existing.getAllocationId() != null && existing.getReservedAmount() != null) {
              mapper.releaseAllocationInvoiceQuota(tenantId, existing.getAllocationId(), existing.getReservedAmount());
            } else if (updated != 1) {
              throw new IllegalStateException("Concurrent invoice quota red-flush conflict for app " + applicationId);
            }
          }
        }
        default -> {
        }
      }
    } finally {
      session.clearCache();
    }
  }

  private static BigDecimal capToAvailableQuota(
      FinanceMapper mapper, long tenantId, long allocationId, BigDecimal requested) {
    BigDecimal posted = mapper.findPostedAllocationAmount(tenantId, allocationId);
    if (posted == null) {
      return requested;
    }
    BigDecimal alreadyReserved = mapper.sumInvoiceQuotaReserved(tenantId, allocationId);
    BigDecimal remaining = posted.subtract(alreadyReserved == null ? BigDecimal.ZERO : alreadyReserved);
    if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
      return BigDecimal.ZERO;
    }
    return requested.min(remaining).setScale(2, RoundingMode.HALF_UP);
  }

  private static long parsePositiveLong(String raw, String label) {
    if (raw == null || !raw.matches("[1-9][0-9]*")) {
      throw new IllegalArgumentException("Invalid " + label);
    }
    return Long.parseLong(raw);
  }
}
