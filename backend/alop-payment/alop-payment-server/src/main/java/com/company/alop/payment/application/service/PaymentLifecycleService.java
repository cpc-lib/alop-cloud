package com.company.alop.payment.application.service;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import com.company.alop.payment.infrastructure.persistence.mapper.PaymentMapper;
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
      Map<String, Object> order = mapper.findPaymentOrderByTenantAndNo(tenantId, paymentNo);
      if (order == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      long orderId = toLong(col(order, "id"));
      long resolvedTenantId = toLong(col(order, "tenant_id"));
      long customerId = toLong(col(order, "customer_id"));
      String currency = toStr(col(order, "currency"));
      BigDecimal amount = toDecimal(col(order, "amount"));
      String status = toStr(col(order, "status"));
      Instant expireAt = toInstant(col(order, "expire_at"));

      AttemptView activeAttempt = null;
      Map<String, Object> att = mapper.findLatestPaymentAttempt(resolvedTenantId, orderId);
      if (att != null) {
        String attemptNo = toStr(col(att, "attempt_no"));
        activeAttempt = new AttemptView(
            attemptNo, toStr(col(att, "channel")), toStr(col(att, "payment_method")),
            toStr(col(att, "status")), toInstant(col(att, "expire_at")),
            Map.of("attemptNo", attemptNo));
      }

      List<BusinessTargetCmd> relations = new ArrayList<>();
      for (Map<String, Object> r : mapper.listBusinessRelations(resolvedTenantId, orderId)) {
        relations.add(new BusinessTargetCmd(
            toStr(col(r, "business_type")), toLong(col(r, "business_id")), toDecimal(col(r, "expected_amount"))));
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
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      PaymentMapper mapper = session.getMapper(PaymentMapper.class);
      Map<String, Object> order = mapper.findPaymentOrderByTenantAndNo(tenantId, paymentNo);
      if (order == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      long orderId = toLong(col(order, "id"));
      String status = toStr(col(order, "status"));
      if ("SUCCEEDED".equals(status) || "SUCCESS".equals(status) || "CLOSED".equals(status) || "UNKNOWN".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      Map<String, Object> currentAttempt = mapper.findLatestPaymentAttempt(tenantId, orderId);
      if (currentAttempt != null) {
        String currentStatus = toStr(col(currentAttempt, "status"));
        if ("PREPAY_CREATED".equals(currentStatus)
            || "USER_PAYING".equals(currentStatus)
            || "UNKNOWN".equals(currentStatus)) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      Long resolvedTenant = mapper.findTenantIdByOrderId(orderId);
      if (resolvedTenant == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      return insertAttempt(mapper, resolvedTenant, orderId, channel, paymentMethod.trim(), expireAt, now);
    }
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
      for (Map<String, Object> r : session.getMapper(PaymentMapper.class).listUnknownPayments(limit)) {
        candidates.add(new UnknownPayment(
            toLong(col(r, "id")), toLong(col(r, "tenant_id")), toStr(col(r, "channel")),
            toStr(col(r, "payment_no")), toInt(col(r, "version"))));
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
      for (Map<String, Object> r : session.getMapper(PaymentMapper.class).listUnknownRefunds(limit)) {
        candidates.add(new UnknownRefund(
            toLong(col(r, "id")), toLong(col(r, "tenant_id")), toStr(col(r, "channel")),
            toStr(col(r, "refund_no")), toInt(col(r, "version"))));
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
      Map<String, Object> order = mapper.findPaymentOrderByTenantAndNo(tenantId, paymentNo);
      if (order == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      long orderId = toLong(col(order, "id"));
      String status = toStr(col(order, "status"));
      int version = toInt(col(order, "version"));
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
      Map<String, Object> order = mapper.findPaymentOrderByTenantAndNo(tenantId, paymentNo);
      if (order == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      long orderId = toLong(col(order, "id"));
      List<TransactionView> list = new ArrayList<>();
      for (Map<String, Object> r : mapper.listTransactions(tenantId, orderId)) {
        list.add(new TransactionView(
            toLong(col(r, "id")), toStr(col(r, "channel")), toStr(col(r, "channel_trade_no")),
            toStr(col(r, "transaction_type")), toDecimal(col(r, "amount")),
            toStr(col(r, "currency")), toStr(col(r, "status")),
            toInstant(col(r, "occurred_at"))));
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
    long origTxId;
    try (SqlSession readSession = sqlSessionFactory.openSession(true)) {
      PaymentMapper mapper = readSession.getMapper(PaymentMapper.class);
      Map<String, Object> order = mapper.findPaymentOrderByTenantAndNo(tenantId, paymentNo);
      if (order == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      orderId = toLong(col(order, "id"));
      orderAmt = toDecimal(col(order, "amount"));
      currency = toStr(col(order, "currency"));
      String orderStatus = toStr(col(order, "status"));
      if (!"SUCCEEDED".equals(orderStatus) && !"SUCCESS".equals(orderStatus)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      Long txIdObj = mapper.findLatestSucceededTransactionId(tenantId, orderId);
      origTxId = txIdObj != null ? txIdObj : 0L;
      BigDecimal alreadyRefunded = mapper.sumActiveRefundAmount(tenantId, orderId);
      if (alreadyRefunded == null) alreadyRefunded = BigDecimal.ZERO;
      if (alreadyRefunded.add(amount).compareTo(orderAmt) > 0) {
        throw new BusinessException(REFUND_EXCEEDS_PAID);
      }
    }

    long refundId = idGenerator.getAsLong();
    String refundNo = "REF-" + refundId;
    Instant now = clock.instant();
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        PaymentMapper mapper = session.getMapper(PaymentMapper.class);
        mapper.insertRefundOrder(refundId, tenantId, refundNo, orderId, origTxId, amount, reason.trim());
        if (auditLogWriter != null) {
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, 0L, "REFUND_ORDER", refundId, "REFUND_CREATED",
              null,
              "{\"refundNo\":\"" + refundNo + "\",\"paymentNo\":\"" + safeJson(paymentNo)
                  + "\",\"amount\":\"" + amount.toPlainString() + "\",\"currency\":\"" + safeJson(currency) + "\"}",
              reason.trim(), null, now));
        }
        session.commit();
        committed = true;
        return new RefundOrderView(refundNo, paymentNo, amount, currency, "PENDING_APPROVAL", null);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public RefundOrderView getRefund(long tenantId, String refundNo) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> r = session.getMapper(PaymentMapper.class)
          .findRefundDetailByTenantAndNo(tenantId, refundNo);
      if (r == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      return new RefundOrderView(
          toStr(col(r, "refund_no")), toStr(col(r, "payment_no")), toDecimal(col(r, "refund_amount")),
          toStr(col(r, "currency")), toStr(col(r, "status")), toStr(col(r, "provider_refund_no")));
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
      Map<String, Object> order = mapper.findPaymentOrderByNo(paymentNo.trim());
      if (order == null) {
        return Optional.empty();
      }
      long tenantId = toLong(col(order, "tenant_id"));
      long orderId = toLong(col(order, "id"));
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
      Map<String, Object> refund = mapper.findRefundByNo(refundNo.trim());
      if (refund == null) {
        return Optional.empty();
      }
      long tenantId = toLong(col(refund, "tenant_id"));
      long orderId = toLong(col(refund, "payment_order_id"));
      return resolveOrderMerchantBinding(mapper, tenantId, orderId);
    }
  }

  private static Optional<MerchantCallbackBinding> resolveOrderMerchantBinding(
      PaymentMapper mapper, long tenantId, long orderId) {
    Map<String, Object> attempt = mapper.findLatestPaymentAttempt(tenantId, orderId);
    if (attempt == null) {
      return Optional.empty();
    }
    long merchantConfigId = toLong(col(attempt, "merchant_config_id"));
    if (merchantConfigId <= 0) {
      return Optional.empty();
    }
    Map<String, Object> mc = mapper.findMerchantByTenantAndId(tenantId, merchantConfigId);
    if (mc == null) {
      return Optional.empty();
    }
    return Optional.of(new MerchantCallbackBinding(
        tenantId,
        merchantConfigId,
        toStr(col(mc, "merchant_mode")),
        toStr(col(mc, "merchant_id")),
        toStr(col(mc, "app_id")),
        toStr(col(mc, "credential_ref"))));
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
      Map<String, Object> order = readSession.getMapper(PaymentMapper.class).findPaymentOrderByNo(paymentNo);
      if (order == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      orderId = toLong(col(order, "id"));
      tenantId = toLong(col(order, "tenant_id"));
      customerId = toLong(col(order, "customer_id"));
      orderAmount = toDecimal(col(order, "amount"));
      orderCurrency = toStr(col(order, "currency"));
      status = toStr(col(order, "status"));
      version = toInt(col(order, "version"));

      Map<String, Object> existingTransaction = readSession.getMapper(PaymentMapper.class)
          .findPaymentTransactionByTrade(normChannel, channelTradeNo);
      if (existingTransaction != null) {
        long existingTenantId = toLong(col(existingTransaction, "tenant_id"));
        long existingOrderId = toLong(col(existingTransaction, "payment_order_id"));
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
        Map<String, Object> attempt = readSession.getMapper(PaymentMapper.class)
            .findLatestPaymentAttempt(tenantId, orderId);
        long merchantConfigId = attempt == null ? 0L : toLong(col(attempt, "merchant_config_id"));
        Map<String, Object> merchant = merchantConfigId <= 0
            ? null : readSession.getMapper(PaymentMapper.class).findMerchantByTenantAndId(tenantId, merchantConfigId);
        String boundMerchantId = merchant == null ? null : toStr(col(merchant, "merchant_id"));
        String boundAppId = merchant == null ? null : toStr(col(merchant, "app_id"));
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
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        PaymentMapper mapper = session.getMapper(PaymentMapper.class);
        long txId = idGenerator.getAsLong();
        mapper.insertPaymentTransaction(
            txId, tenantId, orderId, normChannel, channelTradeNo,
            orderAmount, orderCurrency.trim().toUpperCase(), nowDt, bodyHash);
        int transitioned = "CLOSED".equals(status)
            ? mapper.markPaymentOrderLateSucceeded(tenantId, orderId, version, nowDt)
            : mapper.markPaymentOrderSucceeded(tenantId, orderId, version, nowDt);
        if (transitioned != 1) {
          session.rollback();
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
        session.commit();
        committed = true;
        return Map.of("ack", "SUCCESS", "result", "SUCCEEDED", "paymentNo", paymentNo);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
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
      Map<String, Object> r = readSession.getMapper(PaymentMapper.class).findRefundByNo(refundNo);
      if (r == null) {
        throw new BusinessException(PAYMENT_NOT_FOUND);
      }
      refundId = toLong(col(r, "id"));
      tenantId = toLong(col(r, "tenant_id"));
      expectedRefundAmount = toDecimal(col(r, "refund_amount"));
      status = toStr(col(r, "status"));
      version = toInt(col(r, "version"));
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
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        PaymentMapper mapper = session.getMapper(PaymentMapper.class);
        mapper.insertRefundTransaction(
            idGenerator.getAsLong(), tenantId, refundId, providerRefundNo, expectedRefundAmount, nowDt);
        if (mapper.markRefundOrderSucceeded(tenantId, refundId, providerRefundNo, version) != 1) {
          session.rollback();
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
        session.commit();
        committed = true;
        return Map.of("ack", "SUCCESS", "result", "SUCCESS", "refundNo", refundNo);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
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
    Map<String, Object> att = mapper.findLatestPaymentAttempt(tenantId, orderId);
    if (att != null) {
      attemptId = toLong(col(att, "id"));
      attemptNo = toStr(col(att, "attempt_no"));
      paymentMethod = toStr(col(att, "payment_method"));
      Object mc = col(att, "merchant_config_id");
      merchantConfigId = mc == null ? 0L : toLong(mc);
    }
    String providerMerchantId = "";
    String providerAppId = null;
    if (merchantConfigId > 0) {
      Map<String, Object> mcRow = mapper.findMerchantByTenantAndId(tenantId, merchantConfigId);
      if (mcRow != null) {
        providerMerchantId = toStr(col(mcRow, "merchant_id"));
        providerAppId = toStr(col(mcRow, "app_id"));
      }
    } else {
      Map<String, Object> mcRow = mapper.findActiveMerchant(tenantId, channel, toUtc(now));
      if (mcRow != null) {
        providerMerchantId = toStr(col(mcRow, "merchant_id"));
        providerAppId = toStr(col(mcRow, "app_id"));
      }
    }
    List<String> relJson = new ArrayList<>();
    for (Map<String, Object> r : mapper.listBusinessRelations(tenantId, orderId)) {
      relJson.add("{\"businessType\":\"" + escapeJson(toStr(col(r, "business_type")))
          + "\",\"businessId\":" + toLong(col(r, "business_id"))
          + ",\"expectedAmount\":\"" + toDecimal(col(r, "expected_amount")).toPlainString() + "\"}");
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
      for (Map<String, Object> r : session.getMapper(PaymentMapper.class).listMerchants(tenantId)) {
        list.add(new PaymentMerchantView(
            toLong(col(r, "id")), toStr(col(r, "channel")), toStr(col(r, "merchant_mode")),
            maskMerchantId(toStr(col(r, "merchant_id"))), toStr(col(r, "app_id")),
            toStr(col(r, "status")), toInstant(col(r, "effective_from")),
            toInstant(col(r, "effective_to"))));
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
    PaymentMerchantView created = createMerchant(
        tenantId, channel, merchantMode, merchantId, appId, credentialRef, certificateRef,
        effectiveFrom, effectiveTo, createdBy);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(PaymentMapper.class).markMerchantAsEscrow(tenantId, created.id(), escrowAccountId);
    }
    return created;
  }

  private static long resolveActiveMerchantConfigId(
      PaymentMapper mapper, long tenantId, String channel, Instant now) {
    Map<String, Object> row = mapper.findActiveMerchant(tenantId, channel, toUtc(now));
    return row == null ? 0L : toLong(col(row, "id"));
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

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Object col(Map<String, Object> row, String name) {
    if (row.containsKey(name)) return row.get(name);
    String upper = name.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) return row.get(upper);
    return row.get(name.toLowerCase(Locale.ROOT));
  }

  private static long toLong(Object val) {
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static int toInt(Object val) {
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static BigDecimal toDecimal(Object val) {
    if (val == null) return null;
    if (val instanceof BigDecimal bd) return bd;
    return new BigDecimal(String.valueOf(val));
  }

  private static Instant toInstant(Object val) {
    if (val == null) return null;
    if (val instanceof Instant i) return i;
    if (val instanceof Timestamp ts) return ts.toInstant();
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    return Instant.parse(String.valueOf(val));
  }
}
