package cc.ivera.alop.finance.interfaces.mq;

import cc.ivera.alop.finance.application.service.CollectionCreatedEventPublisher;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ReceivableRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.SecurityDepositRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.mapper.FinanceMapper;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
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
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/**
 * Idempotent RabbitMQ consumer translating {@code payment.payment.succeeded.v1} events
 * into {@code alop_finance.collection_record} rows inside a single local transaction guarded
 * by {@link JdbcInboxDeduplicator} and {@code uk_collection_source}.
 */
public class PaymentSucceededConsumer {

  public static final String CONSUMER_GROUP = "alop-finance.payment-succeeded";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final SqlSessionFactory sqlSessionFactory;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;

  public PaymentSucceededConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      LongSupplier idGenerator,
      Clock clock) {
    this(dataSource, inbox, internalContextProvider, idGenerator, clock, null);
  }

  public PaymentSucceededConsumer(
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
            List.of(FinanceMapper.class),
            List.of("mapper/FinanceMapper.xml")),
        inbox,
        internalContextProvider,
        idGenerator,
        clock,
        outboxStore);
  }

  public PaymentSucceededConsumer(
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

  @RabbitListener(queues = "${alop.finance.consumer.payment-succeeded-queue:alop-finance.payment-succeeded}", ackMode = "MANUAL")
  public void onMessage(Message message, Channel channel) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      String payload = new String(message.getBody(), StandardCharsets.UTF_8);
      processPayload(payload);
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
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
    if (root == null || !"payment.payment.succeeded.v1".equals(root.path("eventType").asText())) {
      throw new IllegalArgumentException("Unsupported eventType");
    }
    String eventId = root.path("eventId").asText("");
    long tenantId = parsePositiveLong(root.path("tenantId").asText(""), "tenantId");
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    JsonNode data = root.path("data");
    long txId = data.path("transactionId").asLong(0L);
    long customerId = data.path("customerId").asLong(0L);
    String paymentNo = data.path("paymentNo").asText("");
    String currency = data.path("currency").asText("CNY").trim().toUpperCase();
    String amountRaw = data.path("amount").asText("");
    if (eventId.isBlank() || txId <= 0 || customerId <= 0 || paymentNo.isBlank() || amountRaw.isBlank()) {
      throw new IllegalArgumentException("Missing required payment.payment.succeeded.v1 fields");
    }
    BigDecimal amount = new BigDecimal(amountRaw);
    if (amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("Payment event amount must be positive");
    }
    Instant paidAt = data.hasNonNull("paidAt") ? Instant.parse(data.path("paidAt").asText()) : clock.instant();
    List<DepositTopUpTarget> depositTopUps = parseDepositTopUpTargets(data.path("businessRelations"), amount);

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
            CONSUMER_GROUP,
            eventId,
            aggregateVersion,
            txConn -> insertCollection(txConn, tenantId, txId, customerId, paymentNo, currency, amount, paidAt, depositTopUps));
        conn.commit();
        committed = true;
        return applied;
      } catch (SQLException | RuntimeException | Error ex) {
        try {
          conn.rollback();
          rolledBack = true;
        } catch (SQLException rbEx) {
          ex.addSuppressed(rbEx);
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  private record DepositTopUpTarget(long agreementId, BigDecimal amount) {}

  private static List<DepositTopUpTarget> parseDepositTopUpTargets(JsonNode rels, BigDecimal fallbackAmount) {
    if (rels == null || !rels.isArray() || rels.isEmpty()) {
      return List.of();
    }
    List<DepositTopUpTarget> out = new ArrayList<>();
    for (JsonNode rel : rels) {
      String bizType = rel.path("businessType").asText("").trim();
      long bizId = rel.path("businessId").asLong(0L);
      if ("DEPOSIT_TOP_UP".equalsIgnoreCase(bizType) && bizId > 0) {
        String amtStr = rel.path("expectedAmount").asText("").trim();
        BigDecimal amt = amtStr.isBlank() ? fallbackAmount : new BigDecimal(amtStr);
        if (amt.compareTo(BigDecimal.ZERO) > 0) {
          out.add(new DepositTopUpTarget(bizId, amt.setScale(2, RoundingMode.HALF_UP)));
        }
      }
    }
    return out;
  }

  private void insertCollection(
      Connection txConn,
      long tenantId,
      long txId,
      long customerId,
      String paymentNo,
      String currency,
      BigDecimal amount,
      Instant paidAt,
      List<DepositTopUpTarget> depositTopUps) throws SQLException {
    long collectionId = idGenerator.getAsLong();
    String collectionNo = "COL-PAY-" + txId;
    LocalDateTime paidAtDt = LocalDateTime.ofInstant(paidAt, ZoneOffset.UTC);
    // Do NOT close SqlSession because DefaultSqlSession.close() closes the caller-owned txConn.
    SqlSession session = sqlSessionFactory.openSession(txConn);
    try {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      mapper.insertCollectionRecord(
          collectionId, tenantId, collectionNo, customerId, "ONLINE_PAYMENT",
          "PAYMENT_TRANSACTION", txId, currency, amount, paidAtDt, "UNALLOCATED");
      CollectionCreatedEventPublisher.enqueueIfConfigured(
          txConn, outboxStore, internalContextProvider, idGenerator,
          tenantId, collectionId, "PAYMENT_TRANSACTION", Long.toString(txId),
          customerId, amount, currency, paidAt);
      if (!depositTopUps.isEmpty()) {
        applyDepositTopUps(mapper, tenantId, txId, collectionId, customerId, paymentNo, currency, paidAtDt, depositTopUps);
      }
    } finally {
      session.clearCache();
    }
  }

  private void applyDepositTopUps(
      FinanceMapper mapper,
      long tenantId,
      long txId,
      long collectionId,
      long customerId,
      String paymentNo,
      String currency,
      LocalDateTime paidAtDt,
      List<DepositTopUpTarget> targets) {
    int collectionVersion = 0;
    for (DepositTopUpTarget target : targets) {
      SecurityDepositRowEntity acct = mapper.findSecurityDepositByAgreement(tenantId, target.agreementId());
      if (acct == null || acct.getCustomerId() == null || acct.getCustomerId() != customerId) {
        continue;
      }
      String idemKey = "PAY-TOPUP-" + txId + "-" + target.agreementId();
      if (mapper.findSecurityDepositTransactionByIdempotencyKey(tenantId, acct.getId(), idemKey) != null) {
        continue;
      }
      BigDecimal required = acct.getRequiredAmount() == null ? BigDecimal.ZERO : acct.getRequiredAmount();
      BigDecimal available = acct.getAvailableBalance() == null ? BigDecimal.ZERO : acct.getAvailableBalance();
      BigDecimal newAvail = available.add(target.amount()).setScale(2, RoundingMode.HALF_UP);
      String nextStatus = newAvail.compareTo(required) >= 0 ? "HELD" : "TOP_UP_REQUIRED";
      int ver = acct.getVersion() == null ? 0 : acct.getVersion();
      if (mapper.creditSecurityDeposit(tenantId, acct.getId(), ver, required, target.amount(), nextStatus, paidAtDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      mapper.insertSecurityDepositTransaction(
          idGenerator.getAsLong(), tenantId, acct.getId(), "TOP_UP_RECEIPT", "PAYMENT_TRANSACTION",
          txId, target.amount(), currency,
          "在线支付续租押金补差到账（支付单 " + paymentNo + "）", idemKey, customerId, paidAtDt);
      // Also settle matching AR-DEP-TOPUP-{agreementId} receivable via Collection -> Allocation -> Receivable
      ReceivableRowEntity recv = mapper.findReceivableByNo(tenantId, "AR-DEP-TOPUP-" + target.agreementId());
      if (recv != null && recv.getCustomerId() != null && recv.getCustomerId() == customerId
          && recv.getOutstandingAmount() != null && recv.getOutstandingAmount().compareTo(BigDecimal.ZERO) > 0) {
        BigDecimal allocAmt = target.amount().min(recv.getOutstandingAmount()).setScale(2, RoundingMode.HALF_UP);
        int recvVer = recv.getVersion() == null ? 0 : recv.getVersion();
        if (allocAmt.signum() > 0) {
          if (mapper.allocateCollectionRecord(tenantId, collectionId, collectionVersion, allocAmt) != 1
              || mapper.allocateReceivable(tenantId, recv.getId(), recvVer, allocAmt, paidAtDt) != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          mapper.insertPaymentAllocation(
              idGenerator.getAsLong(), tenantId, collectionId, recv.getId(), allocAmt, customerId, paidAtDt);
          collectionVersion++;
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
