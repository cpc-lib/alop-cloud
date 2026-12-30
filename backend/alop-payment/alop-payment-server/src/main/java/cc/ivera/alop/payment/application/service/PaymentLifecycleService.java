package cc.ivera.alop.payment.application.service;

import cc.ivera.alop.framework.audit.AuditLogEntry;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.framework.outbox.OutboxEvent;
import cc.ivera.alop.payment.infrastructure.persistence.entity.PaymentAttemptRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.entity.PaymentBusinessRelationRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.entity.PaymentOrderRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.entity.PaymentTransactionRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.entity.RefundOrderRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.entity.TenantPaymentMerchantRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.mapper.PaymentMapper;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS service covering payment intents, attempts, provider queries,
 * closes, refunds, callbacks, and masked merchant configs (payment.yaml).
 */
public class PaymentLifecycleService {

  public static final ErrorDefinition PAYMENT_NOT_FOUND =
      new ErrorDefinition("PAYMENT_RESOURCE_NOT_FOUND", 404, false, "Payment resource not found");

  public static final ErrorDefinition PAYMENT_AMOUNT_MISMATCH =
      new ErrorDefinition("PAYMENT_AMOUNT_MISMATCH", 409, false, "Payment amount does not match expected order amount");

  public static final ErrorDefinition PAYMENT_CURRENCY_MISMATCH =
      new ErrorDefinition("PAYMENT_CURRENCY_MISMATCH", 409, false, "Payment currency does not match expected order currency");

  public static final ErrorDefinition PAYMENT_MERCHANT_MISMATCH =
      new ErrorDefinition("PAYMENT_MERCHANT_MISMATCH", 403, false, "Payment callback merchant identity does not match the bound merchant");

  public static final ErrorDefinition PAYMENT_PROVIDER_TRADE_CONFLICT =
      new ErrorDefinition("PAYMENT_PROVIDER_TRADE_CONFLICT", 409, false, "Provider trade number is already bound to another payment order");

  public static final ErrorDefinition REFUND_EXCEEDS_PAID =
      new ErrorDefinition("REFUND_EXCEEDS_PAID", 409, false, "Refund amount exceeds paid transaction amount");

  public static final ErrorDefinition ESCROW_MERCHANT_NOT_CONFIGURED =
      new ErrorDefinition("ESCROW_MERCHANT_NOT_CONFIGURED", 409, false, "未配置生效的预售监管专户商户");

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;
  private final JdbcAuditLogWriter auditLogWriter;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(11);

  public PaymentLifecycleService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC(), null, null, null);
  }

  public PaymentLifecycleService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null, null, null);
  }

  public PaymentLifecycleService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this(dataSource, idGenerator, clock, outboxStore, internalContextProvider, null);
  }

  public PaymentLifecycleService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider,
      JdbcAuditLogWriter auditLogWriter) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(PaymentMapper.class),
            List.of("mapper/PaymentMapper.xml")),
        idGenerator,
        clock,
        outboxStore,
        internalContextProvider,
        auditLogWriter);
  }

  public PaymentLifecycleService(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider,
      JdbcAuditLogWriter auditLogWriter) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
    this.auditLogWriter = auditLogWriter;
  }

  public record BusinessTargetCmd(String businessType, long businessId, BigDecimal expectedAmount) {}

  public record AttemptView(
      String attemptNo, String channel, String paymentMethod, String status,
      Instant expireAt, Map<String, Object> clientAction) {}

  public record PaymentOrderDetailView(
      String paymentNo, long customerId, BigDecimal amount, String currency,
      String status, String processingState, Instant expireAt,
      AttemptView activeAttempt, List<BusinessTargetCmd> businessRelations) {}

  public record TransactionView(
      long transactionId, String channel, String channelTradeNo, String transactionType,
      BigDecimal amount, String currency, String status, Instant occurredAt) {}

  public record RefundOrderView(
      String refundNo, String paymentNo, BigDecimal refundAmount, String currency,
      String status, String providerRefundNo) {}

  public record PaymentMerchantView(
      long id, String channel, String merchantMode, String merchantIdMasked,
      String appId, String status, Instant effectiveFrom, Instant effectiveTo) {}

  public PaymentOrderDetailView createPaymentIntent(
      long tenantId, long customerId, String paymentMethod, BigDecimal expectedTotalAmount,
      String idempotencyKey, List<BusinessTargetCmd> targets) throws SQLException {
    if (paymentMethod == null || paymentMethod.isBlank() || targets == null || targets.isEmpty()) {
      throw new IllegalArgumentException("paymentMethod and targets are required");
    }
    String channel = resolveChannel(paymentMethod);
    BigDecimal total = BigDecimal.ZERO;
    for (BusinessTargetCmd t : targets) {
      BigDecimal amt = t.expectedAmount() != null ? t.expectedAmount() : BigDecimal.ZERO;
      if (amt.compareTo(BigDecimal.ZERO) < 0) {
        throw new IllegalArgumentException("expectedAmount must not be negative");
      }
      total = total.add(amt);
    }
    if (expectedTotalAmount != null && total.compareTo(expectedTotalAmount) != 0) {
      throw new BusinessException(PAYMENT_AMOUNT_MISMATCH);
    }

    Instant now = clock.instant();
    Instant expireAt = now.plusSeconds(1800);
    LocalDateTime nowDt = toUtc(now);
    LocalDateTime expireDt = toUtc(expireAt);
    String resolvedIdem = (idempotencyKey == null || idempotencyKey.isBlank())
        ? "pay-idem-" + idGenerator.getAsLong() : idempotencyKey.trim();

    String existingNo;
    try (SqlSession readSession = sqlSessionFactory.openSession(true)) {
      existingNo = readSession.getMapper(PaymentMapper.class).findPaymentNoByIdempotencyKey(tenantId, resolvedIdem);
    }
    if (existingNo != null) {
      return getPaymentDetail(tenantId, existingNo);
    }

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        PaymentMapper mapper = session.getMapper(PaymentMapper.class);
        long orderId = idGenerator.getAsLong();
        String paymentNo = "PAY-" + orderId;
        try {
          mapper.insertPaymentOrder(
              orderId, tenantId, paymentNo, customerId, channel, "CNY", total,
              "PAYING", expireDt, resolvedIdem, nowDt, nowDt);
          for (BusinessTargetCmd t : targets) {
            mapper.insertBusinessRelation(
                idGenerator.getAsLong(), tenantId, orderId,
                t.businessType().trim().toUpperCase(), t.businessId(),
                t.expectedAmount() != null ? t.expectedAmount() : BigDecimal.ZERO);
          }
          AttemptView attempt = insertAttempt(mapper, tenantId, orderId, channel, paymentMethod.trim(), expireAt, now);
          session.commit();
          committed = true;
          return new PaymentOrderDetailView(
              paymentNo, customerId, total, "CNY", "PAYING", "NORMAL", expireAt, attempt, targets);
        } catch (RuntimeException dupEx) {
          if (isDuplicateKey(dupEx)) {
            session.rollback();
            try (SqlSession reloadSession = sqlSessionFactory.openSession(true)) {
              String racedNo = reloadSession.getMapper(PaymentMapper.class)
                  .findPaymentNoByIdempotencyKey(tenantId, resolvedIdem);
              if (racedNo != null) {
                return getPaymentDetail(tenantId, racedNo);
              }
            }
          }
          throw dupEx;
        }
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public PaymentOrderDetailView getPaymentDetail(long tenantId, String paymentNo) throws SQLException {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      PaymentMapper mapper = session.getMapper(PaymentMapper.class);
      PaymentOrderRowEntity order = mapper.findPaymentOrderByTenantAndNo(tenantId, paymentNo);
      if (order == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      long orderId = order.getId();
      long resolvedTenantId = order.getTenantId();
      long customerId = order.getCustomerId();
      String currency = order.getCurrency();
      BigDecimal amount = order.getAmount();
      String status = order.getStatus();
      Instant expireAt = toInstant(order.getExpireAt());

      AttemptView activeAttempt = null;
      PaymentAttemptRowEntity att = mapper.findLatestPaymentAttempt(resolvedTenantId, orderId);
      if (att != null) {
        String attemptNo = att.getAttemptNo();
        activeAttempt = new AttemptView(
            attemptNo, att.getChannel(), att.getPaymentMethod(),
            att.getStatus(), toInstant(att.getExpireAt()),
            Map.of("attemptNo", attemptNo));
      }

      List<BusinessTargetCmd> relations = new ArrayList<>();
      for (PaymentBusinessRelationRowEntity r : mapper.listBusinessRelations(resolvedTenantId, orderId)) {
        relations.add(new BusinessTargetCmd(
            r.getBusinessType(), r.getBusinessId(), r.getExpectedAmount()));
      }
      String procState = "UNKNOWN".equals(status) ? "UNKNOWN" : "NORMAL";
      return new PaymentOrderDetailView(
          paymentNo, customerId, amount, currency, status, procState, expireAt, activeAttempt, relations);
    }
  }

  public AttemptView createPaymentAttempt(long tenantId, String paymentNo, String paymentMethod) throws SQLException {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (paymentMethod == null || paymentMethod.isBlank()) {
      throw new IllegalArgumentException("paymentMethod is required");
    }
    String channel = resolveChannel(paymentMethod);
    Instant now = clock.instant();
    Instant expireAt = now.plusSeconds(1800);
    LocalDateTime nowDt = toUtc(now);
    long orderId;
    int expectedVersion;
    try (SqlSession readSession = sqlSessionFactory.openSession(true)) {
      PaymentOrderRowEntity order = readSession.getMapper(PaymentMapper.class)
          .findPaymentOrderByTenantAndNo(tenantId, paymentNo);
      if (order == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      orderId = order.getId();
      expectedVersion = order.getVersion() == null ? 0 : order.getVersion();
      String status = order.getStatus();
      if ("SUCCEEDED".equals(status) || "SUCCESS".equals(status) || "CLOSED".equals(status) || "UNKNOWN".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
    return inLocalTransaction(session -> {
      PaymentMapper mapper = session.getMapper(PaymentMapper.class);
      // CAS-bump payment_order version FIRST to serialize concurrent attempts and closePayment lock-freely.
      if (mapper.bumpPaymentOrderForAttemptCas(tenantId, orderId, expectedVersion, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      PaymentAttemptRowEntity currentAttempt = mapper.findLatestPaymentAttempt(tenantId, orderId);
      if (currentAttempt != null) {
        String currentStatus = currentAttempt.getStatus();
        if ("PREPAY_CREATED".equals(currentStatus)
            || "USER_PAYING".equals(currentStatus)
            || "UNKNOWN".equals(currentStatus)) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      return insertAttempt(mapper, tenantId, orderId, channel, paymentMethod.trim(), expireAt, now);
    });
  }

  public PaymentOrderDetailView queryPaymentProvider(long tenantId, String paymentNo) throws SQLException {
    // Provider query reads authoritative server state without ever forcing SUCCESS directly.
    return getPaymentDetail(tenantId, paymentNo);
  }

  /**
   * Lock-free batch reconciliation for {@code UNKNOWN} payment orders. Queries the external provider
   * strictly outside any DB transaction, delegates verified {@code SUCCEEDED} outcomes through
   * {@link #handlePaymentCallback} (preserving amount/currency checks and Outbox emission), and
   * never blindly retries or forces success when outcome remains {@code UNKNOWN}/{@code PENDING}.
   */
  public int reconcileUnknownPayments(PaymentProviderQueryPort providerPort, int batchSize) throws SQLException {
    Objects.requireNonNull(providerPort, "providerPort must not be null");
    int limit = Math.max(1, Math.min(batchSize, 500));
    record UnknownPayment(long id, long tenantId, String channel, String paymentNo, int version) {}
    List<UnknownPayment> candidates = new ArrayList<>();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      for (PaymentOrderRowEntity r : session.getMapper(PaymentMapper.class).listUnknownPayments(limit)) {
        candidates.add(new UnknownPayment(
            r.getId(), r.getTenantId(), r.getChannel(),
            r.getPaymentNo(), r.getVersion() == null ? 0 : r.getVersion()));
      }
    }
    int resolved = 0;
    LocalDateTime nowDt = toUtc(clock.instant());
    for (UnknownPayment c : candidates) {
      PaymentProviderQueryPort.QueryResult res;
      try {
        res = providerPort.queryPayment(c.tenantId(), c.channel(), c.paymentNo());
      } catch (RuntimeException ex) {
        continue;
      }
      if (res == null || res.outcome() == null) {
        continue;
      }
      String outcome = res.outcome().trim().toUpperCase();
      if ("SUCCEEDED".equals(outcome) || "SUCCESS".equals(outcome)) {
        try {
          handlePaymentCallback(
              c.channel(), c.paymentNo(), res.providerTradeNo(),
              res.amount(), res.currency(), true, "query:" + c.paymentNo());
          resolved++;
        } catch (BusinessException ex) {
          // Amount/currency mismatch already recorded integration_task; CAS conflict skips safely.
        }
      } else if ("CLOSED".equals(outcome) || "FAILED".equals(outcome)) {
        try (SqlSession session = sqlSessionFactory.openSession(true)) {
          if (session.getMapper(PaymentMapper.class).closeUnknownPayment(c.tenantId(), c.id(), c.version(), nowDt) == 1) {
            resolved++;
          }
        }
      }
    }
    return resolved;
  }

  /**
   * Lock-free batch reconciliation for {@code UNKNOWN} refund orders. Calls the provider strictly
   * outside DB transactions and applies verified outcomes via conditional CAS.
   */
  public int reconcileUnknownRefunds(PaymentProviderQueryPort providerPort, int batchSize) throws SQLException {
    Objects.requireNonNull(providerPort, "providerPort must not be null");
    int limit = Math.max(1, Math.min(batchSize, 500));
    record UnknownRefund(long id, long tenantId, String channel, String refundNo, int version) {}
    List<UnknownRefund> candidates = new ArrayList<>();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      for (RefundOrderRowEntity r : session.getMapper(PaymentMapper.class).listUnknownRefunds(limit)) {
        candidates.add(new UnknownRefund(
            r.getId(), r.getTenantId(), r.getChannel(),
            r.getRefundNo(), r.getVersion() == null ? 0 : r.getVersion()));
      }
    }
    int resolved = 0;
    for (UnknownRefund c : candidates) {
      PaymentProviderQueryPort.QueryResult res;
      try {
        res = providerPort.queryRefund(c.tenantId(), c.channel(), c.refundNo());
      } catch (RuntimeException ex) {
        continue;
      }
      if (res == null || res.outcome() == null) {
        continue;
      }
      String outcome = res.outcome().trim().toUpperCase();
      if ("SUCCESS".equals(outcome) || "SUCCEEDED".equals(outcome)) {
        try {
          handleRefundCallback(
              c.channel(), c.refundNo(), res.providerTradeNo(),
              res.amount(), true, "query:" + c.refundNo());
          resolved++;
        } catch (BusinessException ex) {
          // Mismatch task already recorded; CAS conflict skips safely.
        }
      } else if ("FAILED".equals(outcome)) {
        try (SqlSession session = sqlSessionFactory.openSession(true)) {
          if (session.getMapper(PaymentMapper.class).markUnknownRefundFailed(c.tenantId(), c.id(), c.version()) == 1) {
            resolved++;
          }
        }
      }
    }
    return resolved;
  }

  public PaymentOrderDetailView closePayment(long tenantId, String paymentNo) throws SQLException {
    LocalDateTime nowDt = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      PaymentMapper mapper = session.getMapper(PaymentMapper.class);
      PaymentOrderRowEntity order = mapper.findPaymentOrderByTenantAndNo(tenantId, paymentNo);
      if (order == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      long orderId = order.getId();
      String status = order.getStatus();
      int version = order.getVersion() == null ? 0 : order.getVersion();
      if ("CLOSED".equals(status)) {
        return getPaymentDetail(tenantId, paymentNo);
      }
      if ("SUCCEEDED".equals(status) || "SUCCESS".equals(status) || "REFUNDED".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      if (mapper.closePaymentOrder(tenantId, orderId, version, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
    return getPaymentDetail(tenantId, paymentNo);
  }

  public List<TransactionView> listTransactions(long tenantId, String paymentNo) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      PaymentMapper mapper = session.getMapper(PaymentMapper.class);
      PaymentOrderRowEntity order = mapper.findPaymentOrderByTenantAndNo(tenantId, paymentNo);
      if (order == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      long orderId = order.getId();
      List<TransactionView> list = new ArrayList<>();
      for (PaymentTransactionRowEntity r : mapper.listTransactions(tenantId, orderId)) {
        list.add(new TransactionView(
            r.getId(), r.getChannel(), r.getChannelTradeNo(),
            r.getTransactionType(), r.getAmount(),
            r.getCurrency(), r.getStatus(),
            toInstant(r.getOccurredAt())));
      }
      return list;
    }
  }

  public RefundOrderView createRefund(
      long tenantId, String paymentNo, BigDecimal amount, String reason) throws SQLException {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0 || reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("amount and reason are required");
    }
    long orderId;
    BigDecimal orderAmt;
    String currency;
    int expectedOrderVersion;
    try (SqlSession readSession = sqlSessionFactory.openSession(true)) {
      PaymentMapper mapper = readSession.getMapper(PaymentMapper.class);
      PaymentOrderRowEntity order = mapper.findPaymentOrderByTenantAndNo(tenantId, paymentNo);
      if (order == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      orderId = order.getId();
      orderAmt = order.getAmount();
      currency = order.getCurrency();
      expectedOrderVersion = order.getVersion() == null ? 0 : order.getVersion();
      String orderStatus = order.getStatus();
      if (!"SUCCEEDED".equals(orderStatus) && !"SUCCESS".equals(orderStatus)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }

    long refundId = idGenerator.getAsLong();
    String refundNo = "REF-" + refundId;
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    return inLocalTransaction(session -> {
      PaymentMapper mapper = session.getMapper(PaymentMapper.class);
      // CAS-bump parent payment_order version FIRST so InnoDB serializes concurrent refunds before MVCC ReadView.
      if (mapper.bumpPaymentOrderForRefundCas(tenantId, orderId, expectedOrderVersion, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      Long txIdObj = mapper.findLatestSucceededTransactionId(tenantId, orderId);
      long origTxId = txIdObj != null ? txIdObj : 0L;
      BigDecimal alreadyRefunded = mapper.sumActiveRefundAmount(tenantId, orderId);
      if (alreadyRefunded == null) alreadyRefunded = BigDecimal.ZERO;
      if (alreadyRefunded.add(amount).compareTo(orderAmt) > 0) {
        throw new BusinessException(REFUND_EXCEEDS_PAID);
      }
      mapper.insertRefundOrder(refundId, tenantId, refundNo, orderId, origTxId, amount, reason.trim());
      if (auditLogWriter != null) {
        auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
            tenantId, 0L, "REFUND_ORDER", refundId, "REFUND_CREATED",
            null,
            "{\"refundNo\":\"" + refundNo + "\",\"paymentNo\":\"" + safeJson(paymentNo)
                + "\",\"amount\":\"" + amount.toPlainString() + "\",\"currency\":\"" + safeJson(currency) + "\"}",
            reason.trim(), null, now));
      }
      return new RefundOrderView(refundNo, paymentNo, amount, currency, "PENDING_APPROVAL", null);
    });
  }

  public RefundOrderView getRefund(long tenantId, String refundNo) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      RefundOrderRowEntity r = session.getMapper(PaymentMapper.class)
          .findRefundDetailByTenantAndNo(tenantId, refundNo);
      if (r == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      return new RefundOrderView(
          r.getRefundNo(), r.getPaymentNo(), r.getRefundAmount(),
          r.getCurrency(), r.getStatus(), r.getProviderRefundNo());
    }
  }

  public RefundOrderView queryRefundProvider(long tenantId, String refundNo) throws SQLException {
    return getRefund(tenantId, refundNo);
  }

  public record MerchantCallbackBinding(
      long tenantId, long merchantConfigId, String merchantMode,
      String merchantId, String appId, String credentialRef) {
    public boolean isTenantDirect() {
      return "TENANT_DIRECT".equalsIgnoreCase(merchantMode);
    }
  }

  /**
   * Read-only lookup of the merchant configuration bound to a payment order by globally unique {@code paymentNo}.
   * Never mutates state; used solely to pick the bound tenant's verification key BEFORE accepting a callback.
   */
  public Optional<MerchantCallbackBinding> findPaymentCallbackBinding(String paymentNo) throws SQLException {
    if (paymentNo == null || paymentNo.isBlank()) {
      return Optional.empty();
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      PaymentMapper mapper = session.getMapper(PaymentMapper.class);
      PaymentOrderRowEntity order = mapper.findPaymentOrderByNo(paymentNo.trim());
      if (order == null) {
        return Optional.empty();
      }
      long tenantId = order.getTenantId();
      long orderId = order.getId();
      return resolveOrderMerchantBinding(mapper, tenantId, orderId);
    }
  }

  /**
   * Read-only lookup of the merchant configuration bound to a refund's parent payment order by {@code refundNo}.
   */
  public Optional<MerchantCallbackBinding> findRefundCallbackBinding(String refundNo) throws SQLException {
    if (refundNo == null || refundNo.isBlank()) {
      return Optional.empty();
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      PaymentMapper mapper = session.getMapper(PaymentMapper.class);
      RefundOrderRowEntity refund = mapper.findRefundByNo(refundNo.trim());
      if (refund == null || refund.getPaymentOrderId() == null) {
        return Optional.empty();
      }
      long tenantId = refund.getTenantId();
      long orderId = refund.getPaymentOrderId();
      return resolveOrderMerchantBinding(mapper, tenantId, orderId);
    }
  }

  private static Optional<MerchantCallbackBinding> resolveOrderMerchantBinding(
      PaymentMapper mapper, long tenantId, long orderId) {
    PaymentAttemptRowEntity attempt = mapper.findLatestPaymentAttempt(tenantId, orderId);
    if (attempt == null) {
      return Optional.empty();
    }
    long merchantConfigId = attempt.getMerchantConfigId() == null ? 0L : attempt.getMerchantConfigId();
    if (merchantConfigId <= 0) {
      return Optional.empty();
    }
    TenantPaymentMerchantRowEntity mc = mapper.findMerchantByTenantAndId(tenantId, merchantConfigId);
    if (mc == null) {
      return Optional.empty();
    }
    return Optional.of(new MerchantCallbackBinding(
        tenantId,
        merchantConfigId,
        mc.getMerchantMode(),
        mc.getMerchantId(),
        mc.getAppId(),
        mc.getCredentialRef()));
  }

  public Map<String, Object> handlePaymentCallback(
      String channel, String paymentNo, String channelTradeNo, BigDecimal amount,
      String currency, boolean signatureValid, String bodyHash) throws SQLException {
    return handlePaymentCallback(
        channel, paymentNo, channelTradeNo, amount, currency, signatureValid, bodyHash, null, null);
  }

  /** Handles only provider-verified facts; callback tenant fields are intentionally not accepted. */
  public Map<String, Object> handlePaymentCallback(
      String channel, String paymentNo, String channelTradeNo, BigDecimal amount,
      String currency, boolean signatureValid, String bodyHash,
      String callbackMerchantId, String callbackAppId) throws SQLException {
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    String normChannel = channel.trim().toUpperCase();
    if (!signatureValid) {
      logCb(0L, normChannel, "PAYMENT", paymentNo, bodyHash, false, "REJECTED_SIGNATURE", nowDt);
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    long tenantId;
    long orderId;
    long customerId;
    BigDecimal orderAmount;
    String orderCurrency;
    String status;
    int version;
    try (SqlSession readSession = sqlSessionFactory.openSession(true)) {
      PaymentOrderRowEntity order = readSession.getMapper(PaymentMapper.class).findPaymentOrderByNo(paymentNo);
      if (order == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      orderId = order.getId();
      tenantId = order.getTenantId();
      customerId = order.getCustomerId();
      orderAmount = order.getAmount();
      orderCurrency = order.getCurrency();
      status = order.getStatus();
      version = order.getVersion() == null ? 0 : order.getVersion();

      PaymentTransactionRowEntity existingTransaction = readSession.getMapper(PaymentMapper.class)
          .findPaymentTransactionByTrade(normChannel, channelTradeNo);
      if (existingTransaction != null) {
        long existingTenantId = existingTransaction.getTenantId();
        long existingOrderId = existingTransaction.getPaymentOrderId();
        if (existingTenantId != tenantId || existingOrderId != orderId) {
          logCb(tenantId, normChannel, "PAYMENT", paymentNo, bodyHash, true,
              "REJECTED_PROVIDER_TRADE_CONFLICT", nowDt);
          recordMismatchTask(tenantId, "PAYMENT", orderId, PAYMENT_PROVIDER_TRADE_CONFLICT.code(),
              "provider trade number is already bound to another order", nowDt);
          throw new BusinessException(PAYMENT_PROVIDER_TRADE_CONFLICT);
        }
        logCb(tenantId, normChannel, "PAYMENT", paymentNo, bodyHash, true, "IDEMPOTENT_REPLAY", nowDt);
        return Map.of("ack", "SUCCESS", "result", "IDEMPOTENT_REPLAY", "paymentNo", paymentNo);
      }

      if (callbackMerchantId != null || callbackAppId != null) {
        PaymentAttemptRowEntity attempt = readSession.getMapper(PaymentMapper.class)
            .findLatestPaymentAttempt(tenantId, orderId);
        long merchantConfigId = (attempt == null || attempt.getMerchantConfigId() == null)
            ? 0L : attempt.getMerchantConfigId();
        TenantPaymentMerchantRowEntity merchant = merchantConfigId <= 0
            ? null : readSession.getMapper(PaymentMapper.class).findMerchantByTenantAndId(tenantId, merchantConfigId);
        String boundMerchantId = merchant == null ? null : merchant.getMerchantId();
        String boundAppId = merchant == null ? null : merchant.getAppId();
        if (!Objects.equals(boundMerchantId, callbackMerchantId)
            || !Objects.equals(boundAppId, callbackAppId)) {
          logCb(tenantId, normChannel, "PAYMENT", paymentNo, bodyHash, true,
              "REJECTED_MERCHANT_MISMATCH", nowDt);
          recordMismatchTask(tenantId, "PAYMENT", orderId, PAYMENT_MERCHANT_MISMATCH.code(),
              "callback merchant identity does not match bound config", nowDt);
          throw new BusinessException(PAYMENT_MERCHANT_MISMATCH);
        }
      }
    }
    if ("SUCCEEDED".equals(status) || "SUCCESS".equals(status)) {
      logCb(tenantId, normChannel, "PAYMENT", paymentNo, bodyHash, true, "IDEMPOTENT_REPLAY", nowDt);
      return Map.of("ack", "SUCCESS", "result", "IDEMPOTENT_REPLAY", "paymentNo", paymentNo);
    }
    if (amount == null || orderAmount == null || orderAmount.compareTo(amount) != 0) {
      logCb(tenantId, normChannel, "PAYMENT", paymentNo, bodyHash, true, "REJECTED_AMOUNT_MISMATCH", nowDt);
      recordMismatchTask(tenantId, "PAYMENT", orderId, "PAYMENT_AMOUNT_MISMATCH",
          "paymentNo=" + paymentNo + ", expected=" + orderAmount + ", actual=" + amount, nowDt);
      throw new BusinessException(PAYMENT_AMOUNT_MISMATCH);
    }
    String normCurrency = currency == null ? "" : currency.trim().toUpperCase();
    if (orderCurrency == null || normCurrency.isEmpty() || !orderCurrency.trim().equalsIgnoreCase(normCurrency)) {
      logCb(tenantId, normChannel, "PAYMENT", paymentNo, bodyHash, true, "REJECTED_CURRENCY_MISMATCH", nowDt);
      recordMismatchTask(tenantId, "PAYMENT", orderId, "PAYMENT_CURRENCY_MISMATCH",
          "paymentNo=" + paymentNo + ", expected=" + orderCurrency + ", actual=" + normCurrency, nowDt);
      throw new BusinessException(PAYMENT_CURRENCY_MISMATCH);
    }
    String resolvedProviderMerchantId = callbackMerchantId != null ? callbackMerchantId.trim() : "";
    try {
      return inLocalTransaction(session -> {
        PaymentMapper mapper = session.getMapper(PaymentMapper.class);
        String effectiveProviderMerchantId = resolvedProviderMerchantId;
        if (effectiveProviderMerchantId.isEmpty()) {
          PaymentAttemptRowEntity att = mapper.findLatestPaymentAttempt(tenantId, orderId);
          long mcId = (att == null || att.getMerchantConfigId() == null) ? 0L : att.getMerchantConfigId();
          if (mcId > 0) {
            TenantPaymentMerchantRowEntity mc = mapper.findMerchantByTenantAndId(tenantId, mcId);
            if (mc != null && mc.getMerchantId() != null) {
              effectiveProviderMerchantId = mc.getMerchantId().trim();
            }
          }
        }
        long txId = idGenerator.getAsLong();
        mapper.insertPaymentTransaction(
            txId, tenantId, orderId, normChannel, effectiveProviderMerchantId, channelTradeNo,
            orderAmount, orderCurrency.trim().toUpperCase(), nowDt, bodyHash);
        int transitioned = "CLOSED".equals(status)
            ? mapper.markPaymentOrderLateSucceeded(tenantId, orderId, version, nowDt)
            : mapper.markPaymentOrderSucceeded(tenantId, orderId, version, nowDt);
        if (transitioned != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (outboxStore != null && internalContextProvider != null) {
          enqueuePaymentSucceeded(
              session, mapper, tenantId, orderId, version + 1, paymentNo, txId,
              normChannel, channelTradeNo, customerId, orderAmount, orderCurrency.trim().toUpperCase(), now);
        }
        mapper.insertCallbackLog(
            idGenerator.getAsLong(), tenantId, normChannel, paymentNo,
            bodyHash != null ? bodyHash : "PAYMENT", 1, "SUCCEEDED", nowDt);
        return Map.of("ack", "SUCCESS", "result", "SUCCEEDED", "paymentNo", paymentNo);
      });
    } catch (RuntimeException dupEx) {
      if (isDuplicateKey(dupEx)) {
        try (SqlSession reload = sqlSessionFactory.openSession(true)) {
          PaymentTransactionRowEntity racedTx = reload.getMapper(PaymentMapper.class)
              .findPaymentTransactionByTrade(normChannel, channelTradeNo);
          if (racedTx != null) {
            if (racedTx.getTenantId() != tenantId || racedTx.getPaymentOrderId() != orderId) {
              logCb(tenantId, normChannel, "PAYMENT", paymentNo, bodyHash, true,
                  "REJECTED_PROVIDER_TRADE_CONFLICT", nowDt);
              throw new BusinessException(PAYMENT_PROVIDER_TRADE_CONFLICT);
            }
            logCb(tenantId, normChannel, "PAYMENT", paymentNo, bodyHash, true, "IDEMPOTENT_REPLAY", nowDt);
            return Map.of("ack", "SUCCESS", "result", "IDEMPOTENT_REPLAY", "paymentNo", paymentNo);
          }
        }
      }
      throw dupEx;
    }
  }

  public Map<String, Object> handleRefundCallback(
      String channel, String refundNo, String providerRefundNo, BigDecimal amount,
      boolean signatureValid, String bodyHash) throws SQLException {
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    String normChannel = channel.trim().toUpperCase();
    if (!signatureValid) {
      logCb(0L, normChannel, "REFUND", refundNo, bodyHash, false, "REJECTED_SIGNATURE", nowDt);
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    long refundId;
    long tenantId;
    BigDecimal expectedRefundAmount;
    String status;
    int version;
    try (SqlSession readSession = sqlSessionFactory.openSession(true)) {
      RefundOrderRowEntity r = readSession.getMapper(PaymentMapper.class).findRefundByNo(refundNo);
      if (r == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      refundId = r.getId();
      tenantId = r.getTenantId();
      expectedRefundAmount = r.getRefundAmount();
      status = r.getStatus();
      version = r.getVersion() == null ? 0 : r.getVersion();
    }
    if ("SUCCESS".equals(status)) {
      return Map.of("ack", "SUCCESS", "result", "IDEMPOTENT_REPLAY", "refundNo", refundNo);
    }
    if (amount == null || expectedRefundAmount == null || expectedRefundAmount.compareTo(amount) != 0) {
      logCb(tenantId, normChannel, "REFUND", refundNo, bodyHash, true, "REJECTED_AMOUNT_MISMATCH", nowDt);
      recordMismatchTask(tenantId, "REFUND", refundId, "REFUND_AMOUNT_MISMATCH",
          "refundNo=" + refundNo + ", expected=" + expectedRefundAmount + ", actual=" + amount, nowDt);
      throw new BusinessException(PAYMENT_AMOUNT_MISMATCH);
    }
    long resolvedPaymentOrderId;
    try (SqlSession readSession = sqlSessionFactory.openSession(true)) {
      RefundOrderRowEntity r = readSession.getMapper(PaymentMapper.class).findRefundByNo(refundNo);
      resolvedPaymentOrderId = (r != null && r.getPaymentOrderId() != null) ? r.getPaymentOrderId() : 0L;
    }
    try {
      return inLocalTransaction(session -> {
        PaymentMapper mapper = session.getMapper(PaymentMapper.class);
        long merchantConfigId = 0L;
        if (resolvedPaymentOrderId > 0) {
          PaymentAttemptRowEntity att = mapper.findLatestPaymentAttempt(tenantId, resolvedPaymentOrderId);
          if (att != null && att.getMerchantConfigId() != null) {
            merchantConfigId = att.getMerchantConfigId();
          }
        }
        mapper.insertRefundTransaction(
            idGenerator.getAsLong(), tenantId, refundId, normChannel, merchantConfigId,
            providerRefundNo, expectedRefundAmount, nowDt);
        if (mapper.markRefundOrderSucceeded(tenantId, refundId, providerRefundNo, version) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, 0L, "REFUND_ORDER", refundId, "REFUND_SUCCEEDED",
              "{\"status\":\"" + safeJson(status) + "\",\"version\":" + version + "}",
              "{\"status\":\"SUCCESS\",\"refundNo\":\"" + safeJson(refundNo)
                  + "\",\"providerRefundNo\":\"" + safeJson(providerRefundNo)
                  + "\",\"amount\":\"" + expectedRefundAmount.toPlainString() + "\"}",
              null, null, now));
        }
        return Map.of("ack", "SUCCESS", "result", "SUCCESS", "refundNo", refundNo);
      });
    } catch (RuntimeException dupEx) {
      if (isDuplicateKey(dupEx)) {
        try (SqlSession reload = sqlSessionFactory.openSession(true)) {
          RefundOrderRowEntity latest = reload.getMapper(PaymentMapper.class).findRefundByNo(refundNo);
          if (latest != null && "SUCCESS".equals(latest.getStatus())) {
            return Map.of("ack", "SUCCESS", "result", "IDEMPOTENT_REPLAY", "refundNo", refundNo);
          }
        }
        throw new BusinessException(PAYMENT_PROVIDER_TRADE_CONFLICT);
      }
      throw dupEx;
    }
  }

  private void enqueuePaymentSucceeded(
      SqlSession session, PaymentMapper mapper, long tenantId, long orderId, long aggregateVersion, String paymentNo,
      long txId, String channel, String channelTradeNo, long customerId,
      BigDecimal amount, String currency, Instant now) throws SQLException {
    long attemptId = 0L;
    String attemptNo = paymentNo + "-ATT-1";
    String paymentMethod = channel;
    long merchantConfigId = 0L;
    PaymentAttemptRowEntity att = mapper.findLatestPaymentAttempt(tenantId, orderId);
    if (att != null) {
      attemptId = att.getId();
      attemptNo = att.getAttemptNo();
      paymentMethod = att.getPaymentMethod();
      merchantConfigId = att.getMerchantConfigId() == null ? 0L : att.getMerchantConfigId();
    }
    String providerMerchantId = "";
    String providerAppId = null;
    if (merchantConfigId > 0) {
      TenantPaymentMerchantRowEntity mcRow = mapper.findMerchantByTenantAndId(tenantId, merchantConfigId);
      if (mcRow != null) {
        providerMerchantId = mcRow.getMerchantId();
        providerAppId = mcRow.getAppId();
      }
    } else {
      TenantPaymentMerchantRowEntity mcRow = mapper.findActiveMerchant(tenantId, channel, toUtc(now));
      if (mcRow != null) {
        providerMerchantId = mcRow.getMerchantId();
        providerAppId = mcRow.getAppId();
      }
    }
    List<String> relJson = new ArrayList<>();
    for (PaymentBusinessRelationRowEntity r : mapper.listBusinessRelations(tenantId, orderId)) {
      relJson.add("{\"businessType\":\"" + escapeJson(r.getBusinessType())
          + "\",\"businessId\":" + r.getBusinessId()
          + ",\"expectedAmount\":\"" + r.getExpectedAmount().toPlainString() + "\"}");
    }
    String eventId = "evt-" + UUID.randomUUID();
    String appIdField = providerAppId == null ? "null" : ("\"" + escapeJson(providerAppId) + "\"");
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"payment.payment.succeeded.v1\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"PaymentOrder\",\"aggregateId\":\"" + orderId
        + "\",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + now
        + "\",\"data\":{\"paymentOrderId\":" + orderId
        + ",\"paymentNo\":\"" + escapeJson(paymentNo)
        + "\",\"attemptId\":" + attemptId
        + ",\"attemptNo\":\"" + escapeJson(attemptNo)
        + "\",\"transactionId\":" + txId
        + ",\"channel\":\"" + escapeJson(channel)
        + "\",\"paymentMethod\":\"" + escapeJson(paymentMethod)
        + "\",\"channelTradeNo\":\"" + escapeJson(channelTradeNo)
        + "\",\"providerMerchantId\":\"" + escapeJson(providerMerchantId)
        + "\",\"providerAppId\":" + appIdField
        + ",\"customerId\":" + customerId
        + ",\"amount\":\"" + amount.toPlainString()
        + "\",\"currency\":\"" + escapeJson(currency)
        + "\",\"paidAt\":\"" + now
        + "\",\"statusSource\":\"CALLBACK\""
        + ",\"businessRelations\":[" + String.join(",", relJson) + "]}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "PaymentOrder",
        Long.toString(orderId), aggregateVersion, "payment.payment.succeeded.v1", "1.0", payload);
    outboxStore.enqueue(session.getConnection(), internalContextProvider.context(), "alop-payment", evt);
  }

  public List<PaymentMerchantView> listMerchants(long tenantId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<PaymentMerchantView> list = new ArrayList<>();
      for (TenantPaymentMerchantRowEntity r : session.getMapper(PaymentMapper.class).listMerchants(tenantId)) {
        list.add(new PaymentMerchantView(
            r.getId(), r.getChannel(), r.getMerchantMode(),
            maskMerchantId(r.getMerchantId()), r.getAppId(),
            r.getStatus(), toInstant(r.getEffectiveFrom()),
            toInstant(r.getEffectiveTo())));
      }
      return list;
    }
  }

  public PaymentMerchantView createMerchant(
      long tenantId, String channel, String merchantMode, String merchantId, String appId,
      String credentialRef, String certificateRef, Instant effectiveFrom, Instant effectiveTo,
      long createdBy) throws SQLException {
    if (channel == null || merchantMode == null || merchantId == null || credentialRef == null) {
      throw new IllegalArgumentException("channel, merchantMode, merchantId, credentialRef are required");
    }
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    Instant effFrom = effectiveFrom != null ? effectiveFrom : now;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(PaymentMapper.class).insertMerchant(
          id, tenantId, channel.trim().toUpperCase(), merchantMode.trim().toUpperCase(),
          merchantId.trim(), appId, credentialRef.trim(), certificateRef,
          toUtc(effFrom), effectiveTo == null ? null : toUtc(effectiveTo),
          createdBy, toUtc(now), toUtc(now));
    }
    return new PaymentMerchantView(
        id, channel.trim().toUpperCase(), merchantMode.trim().toUpperCase(),
        maskMerchantId(merchantId.trim()), appId, "ACTIVE", effFrom, effectiveTo);
  }

  private AttemptView insertAttempt(
      PaymentMapper mapper, long tenantId, long orderId, String channel, String paymentMethod,
      Instant expireAt, Instant now) {
    long merchantConfigId = resolveActiveMerchantConfigId(mapper, tenantId, channel, now);
    long attemptId = idGenerator.getAsLong();
    String attemptNo = "ATT-" + attemptId;
    LocalDateTime nowDt = toUtc(now);
    mapper.insertPaymentAttempt(
        attemptId, tenantId, attemptNo, orderId, channel, paymentMethod,
        merchantConfigId, "PREQ-" + attemptId, toUtc(expireAt), nowDt, nowDt);
    return new AttemptView(attemptNo, channel, paymentMethod, "PREPAY_CREATED", expireAt,
        Map.of("attemptNo", attemptNo, "channel", channel));
  }

  /** Fail-closed lookup ensuring escrow-flagged sales payments bind strictly to an active ESCROW merchant. */
  public long requireActiveEscrowMerchantConfigId(
      long tenantId, String channel, long escrowAccountId) throws SQLException {
    if (tenantId <= 0 || escrowAccountId <= 0 || channel == null || channel.isBlank()) {
      throw new BusinessException(ESCROW_MERCHANT_NOT_CONFIGURED);
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Long id = session.getMapper(PaymentMapper.class).findActiveEscrowMerchantId(
          tenantId, channel.trim().toUpperCase(), escrowAccountId, toUtc(clock.instant()));
      if (id == null) {
        throw new BusinessException(ESCROW_MERCHANT_NOT_CONFIGURED);
      }
      return id;
    }
  }

  public PaymentMerchantView createEscrowMerchant(
      long tenantId, String channel, String merchantMode, String merchantId, String appId,
      String credentialRef, String certificateRef, Instant effectiveFrom, Instant effectiveTo,
      long escrowAccountId, long createdBy) throws SQLException {
    if (channel == null || merchantMode == null || merchantId == null || credentialRef == null) {
      throw new IllegalArgumentException("channel, merchantMode, merchantId, credentialRef are required");
    }
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    Instant effFrom = effectiveFrom != null ? effectiveFrom : now;
    String normChannel = channel.trim().toUpperCase();
    String normMode = merchantMode.trim().toUpperCase();
    String normMerchantId = merchantId.trim();
    return inLocalTransaction(session -> {
      PaymentMapper mapper = session.getMapper(PaymentMapper.class);
      mapper.insertMerchant(
          id, tenantId, normChannel, normMode, normMerchantId, appId, credentialRef.trim(), certificateRef,
          toUtc(effFrom), effectiveTo == null ? null : toUtc(effectiveTo),
          createdBy, toUtc(now), toUtc(now));
      mapper.markMerchantAsEscrow(tenantId, id, escrowAccountId);
      return new PaymentMerchantView(
          id, normChannel, normMode, maskMerchantId(normMerchantId), appId, "ACTIVE", effFrom, effectiveTo);
    });
  }

  private static boolean isDuplicateKey(Throwable ex) {
    for (Throwable t = ex; t != null; t = t.getCause()) {
      if (t instanceof SQLException sqlEx) {
        if (sqlEx.getErrorCode() == 1062 || "23505".equals(sqlEx.getSQLState())
            || "23000".equals(sqlEx.getSQLState())) {
          return true;
        }
      }
    }
    return false;
  }

  private static long resolveActiveMerchantConfigId(
      PaymentMapper mapper, long tenantId, String channel, Instant now) {
    TenantPaymentMerchantRowEntity row = mapper.findActiveMerchant(tenantId, channel, toUtc(now));
    return row == null ? 0L : row.getId();
  }

  private void recordMismatchTask(
      long tenantId, String businessType, long businessId,
      String errorCode, String errorMessage, LocalDateTime nowDt) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(PaymentMapper.class).insertMismatchTask(
          idGenerator.getAsLong(), tenantId, businessType, businessId, errorCode, errorMessage, nowDt, nowDt);
    }
  }

  private void logCb(
      long tenantId, String channel, String cbType, String paymentNo,
      String bodyHash, boolean sigValid, String result, LocalDateTime nowDt) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(PaymentMapper.class).insertCallbackLog(
          idGenerator.getAsLong(), tenantId, channel, paymentNo,
          bodyHash != null ? bodyHash : cbType, sigValid ? 1 : 0, result, nowDt);
    }
  }

  private static String safeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static String resolveChannel(String paymentMethod) {
    String m = paymentMethod.trim().toUpperCase();
    if (m.startsWith("WECHAT")) return "WECHAT";
    if (m.startsWith("ALIPAY")) return "ALIPAY";
    if (m.startsWith("UNIONPAY")) return "UNIONPAY";
    return m;
  }

  private static String maskMerchantId(String merchantId) {
    if (merchantId == null || merchantId.length() <= 4) return "****";
    return "****" + merchantId.substring(merchantId.length() - 4);
  }

  @FunctionalInterface
  private interface TxWork<T> {
    T run(SqlSession session) throws SQLException;
  }

  private <T> T inLocalTransaction(TxWork<T> work) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      java.sql.Connection conn = session.getConnection();
      boolean switchedAutoCommit = false;
      boolean committed = false;
      try {
        if (conn.getAutoCommit()) {
          conn.setAutoCommit(false);
          switchedAutoCommit = true;
        }
        T result = work.run(session);
        if (switchedAutoCommit) {
          conn.commit();
        } else {
          session.commit();
        }
        committed = true;
        return result;
      } finally {
        if (!committed) {
          try {
            if (switchedAutoCommit) {
              conn.rollback();
            } else {
              session.rollback();
            }
          } catch (SQLException ignored) {
          }
        }
        if (switchedAutoCommit) {
          try {
            conn.setAutoCommit(true);
          } catch (SQLException ignored) {
          }
        }
      }
    }
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }
}
