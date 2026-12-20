package com.company.alop.payment.application.service;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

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

  public static final ErrorDefinition REFUND_EXCEEDS_PAID =
      new ErrorDefinition("REFUND_EXCEEDS_PAID", 409, false, "Refund amount exceeds paid transaction amount");

  private final DataSource dataSource;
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
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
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
    String resolvedIdem = (idempotencyKey == null || idempotencyKey.isBlank())
        ? "pay-idem-" + idGenerator.getAsLong() : idempotencyKey.trim();

    try (Connection conn = dataSource.getConnection()) {
      try (PreparedStatement existing = conn.prepareStatement(
          "SELECT payment_no FROM payment_order WHERE tenant_id = ? AND idempotency_key = ?")) {
        existing.setLong(1, tenantId);
        existing.setString(2, resolvedIdem);
        try (ResultSet rs = existing.executeQuery()) {
          if (rs.next()) {
            return getPaymentDetail(tenantId, rs.getString("payment_no"));
          }
        }
      }

      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        long orderId = idGenerator.getAsLong();
        String paymentNo = "PAY-" + orderId;
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO payment_order (id, tenant_id, payment_no, customer_id, channel, currency, amount, "
                + "status, expire_at, idempotency_key, version, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, 'CNY', ?, 'PAYING', ?, ?, 0, ?, ?)")) {
          ps.setLong(1, orderId);
          ps.setLong(2, tenantId);
          ps.setString(3, paymentNo);
          ps.setLong(4, customerId);
          ps.setString(5, channel);
          ps.setBigDecimal(6, total);
          ps.setTimestamp(7, Timestamp.from(expireAt));
          ps.setString(8, resolvedIdem);
          ps.setTimestamp(9, Timestamp.from(now));
          ps.setTimestamp(10, Timestamp.from(now));
          ps.executeUpdate();
        }
        for (BusinessTargetCmd t : targets) {
          try (PreparedStatement rps = conn.prepareStatement(
              "INSERT INTO payment_business_relation (id, tenant_id, payment_order_id, business_type, "
                  + "business_id, expected_amount) VALUES (?, ?, ?, ?, ?, ?)")) {
            rps.setLong(1, idGenerator.getAsLong());
            rps.setLong(2, tenantId);
            rps.setLong(3, orderId);
            rps.setString(4, t.businessType().trim().toUpperCase());
            rps.setLong(5, t.businessId());
            rps.setBigDecimal(6, t.expectedAmount() != null ? t.expectedAmount() : BigDecimal.ZERO);
            rps.executeUpdate();
          }
        }
        AttemptView attempt = insertAttempt(conn, tenantId, orderId, channel, paymentMethod.trim(), expireAt, now);
        conn.commit();
        committed = true;
        return new PaymentOrderDetailView(
            paymentNo, customerId, total, "CNY", "PAYING", "NORMAL", expireAt, attempt, targets);
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  public PaymentOrderDetailView getPaymentDetail(long tenantId, String paymentNo) throws SQLException {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    try (Connection conn = dataSource.getConnection()) {
      String sql = "SELECT id, tenant_id, payment_no, customer_id, channel, currency, amount, status, expire_at "
          + "FROM payment_order WHERE tenant_id = ? AND payment_no = ?";
      long orderId;
      long customerId;
      String currency;
      BigDecimal amount;
      String status;
      Instant expireAt;
      long resolvedTenantId = tenantId;
      try (PreparedStatement ps = conn.prepareStatement(sql)) {
        ps.setLong(1, tenantId);
        ps.setString(2, paymentNo);
        try (ResultSet rs = ps.executeQuery()) {
          if (!rs.next()) {
            throw new BusinessException(PAYMENT_NOT_FOUND);
          }
          orderId = rs.getLong("id");
          resolvedTenantId = rs.getLong("tenant_id");
          customerId = rs.getLong("customer_id");
          currency = rs.getString("currency");
          amount = rs.getBigDecimal("amount");
          status = rs.getString("status");
          Timestamp exp = rs.getTimestamp("expire_at");
          expireAt = exp == null ? null : exp.toInstant();
        }
      }

      AttemptView activeAttempt = null;
      try (PreparedStatement aps = conn.prepareStatement(
          "SELECT attempt_no, channel, payment_method, status, expire_at FROM payment_attempt "
              + "WHERE tenant_id = ? AND payment_order_id = ? ORDER BY id DESC LIMIT 1")) {
        aps.setLong(1, resolvedTenantId);
        aps.setLong(2, orderId);
        try (ResultSet rs = aps.executeQuery()) {
          if (rs.next()) {
            Timestamp exp = rs.getTimestamp("expire_at");
            activeAttempt = new AttemptView(
                rs.getString("attempt_no"), rs.getString("channel"), rs.getString("payment_method"),
                rs.getString("status"), exp == null ? null : exp.toInstant(),
                Map.of("attemptNo", rs.getString("attempt_no")));
          }
        }
      }

      List<BusinessTargetCmd> relations = new ArrayList<>();
      try (PreparedStatement rps = conn.prepareStatement(
          "SELECT business_type, business_id, expected_amount FROM payment_business_relation "
              + "WHERE tenant_id = ? AND payment_order_id = ? ORDER BY id")) {
        rps.setLong(1, resolvedTenantId);
        rps.setLong(2, orderId);
        try (ResultSet rs = rps.executeQuery()) {
          while (rs.next()) {
            relations.add(new BusinessTargetCmd(
                rs.getString("business_type"), rs.getLong("business_id"), rs.getBigDecimal("expected_amount")));
          }
        }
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
    try (Connection conn = dataSource.getConnection()) {
      long orderId;
      String status;
      try (PreparedStatement ps = conn.prepareStatement(
          "SELECT id, status FROM payment_order WHERE tenant_id = ? AND payment_no = ?")) {
        ps.setLong(1, tenantId);
        ps.setString(2, paymentNo);
        try (ResultSet rs = ps.executeQuery()) {
          if (!rs.next()) throw new BusinessException(PAYMENT_NOT_FOUND);
          orderId = rs.getLong("id");
          status = rs.getString("status");
        }
      }
      if ("SUCCEEDED".equals(status) || "SUCCESS".equals(status) || "CLOSED".equals(status) || "UNKNOWN".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      long resolvedTenant = resolveTenantIdForOrder(conn, orderId);
      return insertAttempt(conn, resolvedTenant, orderId, channel, paymentMethod.trim(), expireAt, now);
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
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, channel, payment_no, version FROM payment_order "
                 + "WHERE status = 'UNKNOWN' ORDER BY updated_at ASC, id ASC LIMIT ?")) {
      ps.setInt(1, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          candidates.add(new UnknownPayment(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("channel"),
              rs.getString("payment_no"), rs.getInt("version")));
        }
      }
    }
    int resolved = 0;
    Instant now = clock.instant();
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
        try (Connection conn = dataSource.getConnection();
             PreparedStatement upd = conn.prepareStatement(
                 "UPDATE payment_order SET status = 'CLOSED', version = version + 1, updated_at = ? "
                     + "WHERE tenant_id = ? AND id = ? AND status = 'UNKNOWN' AND version = ?")) {
          upd.setTimestamp(1, Timestamp.from(now));
          upd.setLong(2, c.tenantId());
          upd.setLong(3, c.id());
          upd.setInt(4, c.version());
          if (upd.executeUpdate() == 1) {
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
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT r.id, r.tenant_id, o.channel, r.refund_no, r.version "
                 + "FROM refund_order r JOIN payment_order o ON r.payment_order_id = o.id AND r.tenant_id = o.tenant_id "
                 + "WHERE r.status = 'UNKNOWN' ORDER BY r.id ASC LIMIT ?")) {
      ps.setInt(1, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          candidates.add(new UnknownRefund(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("channel"),
              rs.getString("refund_no"), rs.getInt("version")));
        }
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
        try (Connection conn = dataSource.getConnection();
             PreparedStatement upd = conn.prepareStatement(
                 "UPDATE refund_order SET status = 'FAILED', version = version + 1 "
                     + "WHERE tenant_id = ? AND id = ? AND status = 'UNKNOWN' AND version = ?")) {
          upd.setLong(1, c.tenantId());
          upd.setLong(2, c.id());
          upd.setInt(3, c.version());
          if (upd.executeUpdate() == 1) {
            resolved++;
          }
        }
      }
    }
    return resolved;
  }

  public PaymentOrderDetailView closePayment(long tenantId, String paymentNo) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      long orderId;
      String status;
      int version;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT id, status, version FROM payment_order WHERE tenant_id = ? AND payment_no = ?")) {
        sel.setLong(1, tenantId);
        sel.setString(2, paymentNo);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) throw new BusinessException(PAYMENT_NOT_FOUND);
          orderId = rs.getLong("id");
          status = rs.getString("status");
          version = rs.getInt("version");
        }
      }
      if ("CLOSED".equals(status)) {
        return getPaymentDetail(tenantId, paymentNo);
      }
      if ("SUCCEEDED".equals(status) || "SUCCESS".equals(status) || "REFUNDED".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      try (PreparedStatement upd = conn.prepareStatement(
          "UPDATE payment_order SET status = 'CLOSED', version = version + 1, updated_at = ? "
              + "WHERE tenant_id = ? AND id = ? AND status IN ('CREATED', 'PENDING', 'PAYING', 'UNKNOWN') AND version = ?")) {
        upd.setTimestamp(1, Timestamp.from(now));
        upd.setLong(2, tenantId);
        upd.setLong(3, orderId);
        upd.setInt(4, version);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      return getPaymentDetail(tenantId, paymentNo);
    }
  }

  public List<TransactionView> listTransactions(long tenantId, String paymentNo) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      long orderId;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT id FROM payment_order WHERE tenant_id = ? AND payment_no = ?")) {
        sel.setLong(1, tenantId);
        sel.setString(2, paymentNo);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) throw new BusinessException(PAYMENT_NOT_FOUND);
          orderId = rs.getLong("id");
        }
      }
      List<TransactionView> list = new ArrayList<>();
      try (PreparedStatement ps = conn.prepareStatement(
          "SELECT id, channel, channel_trade_no, transaction_type, amount, currency, status, occurred_at "
              + "FROM payment_transaction WHERE tenant_id = ? AND payment_order_id = ? ORDER BY id DESC")) {
        ps.setLong(1, tenantId);
        ps.setLong(2, orderId);
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            list.add(new TransactionView(
                rs.getLong("id"), rs.getString("channel"), rs.getString("channel_trade_no"),
                rs.getString("transaction_type"), rs.getBigDecimal("amount"),
                rs.getString("currency"), rs.getString("status"),
                rs.getTimestamp("occurred_at").toInstant()));
          }
        }
      }
      return list;
    }
  }

  public RefundOrderView createRefund(
      long tenantId, String paymentNo, BigDecimal amount, String reason) throws SQLException {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0 || reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("amount and reason are required");
    }
    try (Connection conn = dataSource.getConnection()) {
      long orderId;
      BigDecimal orderAmt;
      String currency;
      String orderStatus;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT id, amount, currency, status FROM payment_order WHERE tenant_id = ? AND payment_no = ?")) {
        sel.setLong(1, tenantId);
        sel.setString(2, paymentNo);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) throw new BusinessException(PAYMENT_NOT_FOUND);
          orderId = rs.getLong("id");
          orderAmt = rs.getBigDecimal("amount");
          currency = rs.getString("currency");
          orderStatus = rs.getString("status");
        }
      }
      if (!"SUCCEEDED".equals(orderStatus) && !"SUCCESS".equals(orderStatus)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }

      long origTxId = 0L;
      try (PreparedStatement tps = conn.prepareStatement(
          "SELECT id FROM payment_transaction WHERE tenant_id = ? AND payment_order_id = ? AND status = 'SUCCEEDED' "
              + "ORDER BY id DESC LIMIT 1")) {
        tps.setLong(1, tenantId);
        tps.setLong(2, orderId);
        try (ResultSet rs = tps.executeQuery()) {
          if (rs.next()) origTxId = rs.getLong("id");
        }
      }

      BigDecimal alreadyRefunded = BigDecimal.ZERO;
      try (PreparedStatement rps = conn.prepareStatement(
          "SELECT COALESCE(SUM(refund_amount), 0) FROM refund_order "
              + "WHERE tenant_id = ? AND payment_order_id = ? AND status IN ('PENDING_APPROVAL', 'APPROVED', 'PROCESSING', 'SUCCESS')")) {
        rps.setLong(1, tenantId);
        rps.setLong(2, orderId);
        try (ResultSet rs = rps.executeQuery()) {
          if (rs.next()) alreadyRefunded = rs.getBigDecimal(1);
        }
      }
      if (alreadyRefunded.add(amount).compareTo(orderAmt) > 0) {
        throw new BusinessException(REFUND_EXCEEDS_PAID);
      }

      long refundId = idGenerator.getAsLong();
      String refundNo = "REF-" + refundId;
      Instant now = clock.instant();
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        try (PreparedStatement ins = conn.prepareStatement(
            "INSERT INTO refund_order (id, tenant_id, refund_no, payment_order_id, original_transaction_id, "
                + "refund_amount, reason, status, version) VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING_APPROVAL', 0)")) {
          ins.setLong(1, refundId);
          ins.setLong(2, tenantId);
          ins.setString(3, refundNo);
          ins.setLong(4, orderId);
          ins.setLong(5, origTxId);
          ins.setBigDecimal(6, amount);
          ins.setString(7, reason.trim());
          ins.executeUpdate();
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, 0L, "REFUND_ORDER", refundId, "REFUND_CREATED",
              null,
              "{\"refundNo\":\"" + refundNo + "\",\"paymentNo\":\"" + safeJson(paymentNo)
                  + "\",\"amount\":\"" + amount.toPlainString() + "\",\"currency\":\"" + safeJson(currency) + "\"}",
              reason.trim(), null, now));
        }
        conn.commit();
        committed = true;
        return new RefundOrderView(refundNo, paymentNo, amount, currency, "PENDING_APPROVAL", null);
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

  public RefundOrderView getRefund(long tenantId, String refundNo) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT r.refund_no, r.refund_amount, r.status, r.provider_refund_no, o.payment_no, o.currency "
                 + "FROM refund_order r JOIN payment_order o ON r.payment_order_id = o.id AND r.tenant_id = o.tenant_id "
                 + "WHERE r.tenant_id = ? AND r.refund_no = ?")) {
      ps.setLong(1, tenantId);
      ps.setString(2, refundNo);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) throw new BusinessException(PAYMENT_NOT_FOUND);
        return new RefundOrderView(
            rs.getString("refund_no"), rs.getString("payment_no"), rs.getBigDecimal("refund_amount"),
            rs.getString("currency"), rs.getString("status"), rs.getString("provider_refund_no"));
      }
    }
  }

  public RefundOrderView queryRefundProvider(long tenantId, String refundNo) throws SQLException {
    return getRefund(tenantId, refundNo);
  }

  public Map<String, Object> handlePaymentCallback(
      String channel, String paymentNo, String channelTradeNo, BigDecimal amount,
      String currency, boolean signatureValid, String bodyHash) throws SQLException {
    Instant now = clock.instant();
    String normChannel = channel.trim().toUpperCase();
    try (Connection conn = dataSource.getConnection()) {
      if (!signatureValid) {
        logCb(conn, 0L, normChannel, "PAYMENT", paymentNo, bodyHash, false, "REJECTED_SIGNATURE", now);
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      long tenantId;
      long orderId;
      long customerId;
      BigDecimal orderAmount;
      String orderCurrency;
      String status;
      int version;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT id, tenant_id, customer_id, amount, currency, status, version FROM payment_order WHERE payment_no = ?")) {
        sel.setString(1, paymentNo);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) throw new BusinessException(PAYMENT_NOT_FOUND);
          orderId = rs.getLong("id");
          tenantId = rs.getLong("tenant_id");
          customerId = rs.getLong("customer_id");
          orderAmount = rs.getBigDecimal("amount");
          orderCurrency = rs.getString("currency");
          status = rs.getString("status");
          version = rs.getInt("version");
        }
      }
      if ("SUCCEEDED".equals(status) || "SUCCESS".equals(status)) {
        logCb(conn, tenantId, normChannel, "PAYMENT", paymentNo, bodyHash, true, "IDEMPOTENT_REPLAY", now);
        return Map.of("ack", "SUCCESS", "result", "IDEMPOTENT_REPLAY", "paymentNo", paymentNo);
      }
      if (amount == null || orderAmount == null || orderAmount.compareTo(amount) != 0) {
        logCb(conn, tenantId, normChannel, "PAYMENT", paymentNo, bodyHash, true, "REJECTED_AMOUNT_MISMATCH", now);
        recordMismatchTask(conn, tenantId, "PAYMENT", orderId, "PAYMENT_AMOUNT_MISMATCH",
            "paymentNo=" + paymentNo + ", expected=" + orderAmount + ", actual=" + amount, now);
        throw new BusinessException(PAYMENT_AMOUNT_MISMATCH);
      }
      String normCurrency = currency == null ? "" : currency.trim().toUpperCase();
      if (orderCurrency == null || normCurrency.isEmpty() || !orderCurrency.trim().equalsIgnoreCase(normCurrency)) {
        logCb(conn, tenantId, normChannel, "PAYMENT", paymentNo, bodyHash, true, "REJECTED_CURRENCY_MISMATCH", now);
        recordMismatchTask(conn, tenantId, "PAYMENT", orderId, "PAYMENT_CURRENCY_MISMATCH",
            "paymentNo=" + paymentNo + ", expected=" + orderCurrency + ", actual=" + normCurrency, now);
        throw new BusinessException(PAYMENT_CURRENCY_MISMATCH);
      }
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        long txId = idGenerator.getAsLong();
        try (PreparedStatement tps = conn.prepareStatement(
            "INSERT INTO payment_transaction (id, tenant_id, payment_order_id, channel, channel_trade_no, "
                + "transaction_type, amount, currency, status, occurred_at, raw_payload_hash) "
                + "VALUES (?, ?, ?, ?, ?, 'PAY', ?, ?, 'SUCCEEDED', ?, ?)")) {
          tps.setLong(1, txId);
          tps.setLong(2, tenantId);
          tps.setLong(3, orderId);
          tps.setString(4, normChannel);
          tps.setString(5, channelTradeNo);
          tps.setBigDecimal(6, orderAmount);
          tps.setString(7, orderCurrency.trim().toUpperCase());
          tps.setTimestamp(8, Timestamp.from(now));
          tps.setString(9, bodyHash);
          tps.executeUpdate();
        }
        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE payment_order SET status = 'SUCCEEDED', version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND status IN ('CREATED', 'PENDING', 'PAYING', 'UNKNOWN') AND version = ?")) {
          upd.setTimestamp(1, Timestamp.from(now));
          upd.setLong(2, tenantId);
          upd.setLong(3, orderId);
          upd.setInt(4, version);
          if (upd.executeUpdate() != 1) {
            conn.rollback();
            rolledBack = true;
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        if (outboxStore != null && internalContextProvider != null) {
          enqueuePaymentSucceeded(
              conn, tenantId, orderId, version + 1, paymentNo, txId,
              normChannel, channelTradeNo, customerId, orderAmount, orderCurrency.trim().toUpperCase(), now);
        }
        logCb(conn, tenantId, normChannel, "PAYMENT", paymentNo, bodyHash, true, "SUCCEEDED", now);
        conn.commit();
        committed = true;
        return Map.of("ack", "SUCCESS", "result", "SUCCEEDED", "paymentNo", paymentNo);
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

  public Map<String, Object> handleRefundCallback(
      String channel, String refundNo, String providerRefundNo, BigDecimal amount,
      boolean signatureValid, String bodyHash) throws SQLException {
    Instant now = clock.instant();
    String normChannel = channel.trim().toUpperCase();
    try (Connection conn = dataSource.getConnection()) {
      if (!signatureValid) {
        logCb(conn, 0L, normChannel, "REFUND", refundNo, bodyHash, false, "REJECTED_SIGNATURE", now);
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      long refundId;
      long tenantId;
      BigDecimal expectedRefundAmount;
      String status;
      int version;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT id, tenant_id, refund_amount, status, version FROM refund_order WHERE refund_no = ?")) {
        sel.setString(1, refundNo);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) throw new BusinessException(PAYMENT_NOT_FOUND);
          refundId = rs.getLong("id");
          tenantId = rs.getLong("tenant_id");
          expectedRefundAmount = rs.getBigDecimal("refund_amount");
          status = rs.getString("status");
          version = rs.getInt("version");
        }
      }
      if ("SUCCESS".equals(status)) {
        return Map.of("ack", "SUCCESS", "result", "IDEMPOTENT_REPLAY", "refundNo", refundNo);
      }
      if (amount == null || expectedRefundAmount == null || expectedRefundAmount.compareTo(amount) != 0) {
        logCb(conn, tenantId, normChannel, "REFUND", refundNo, bodyHash, true, "REJECTED_AMOUNT_MISMATCH", now);
        recordMismatchTask(conn, tenantId, "REFUND", refundId, "REFUND_AMOUNT_MISMATCH",
            "refundNo=" + refundNo + ", expected=" + expectedRefundAmount + ", actual=" + amount, now);
        throw new BusinessException(PAYMENT_AMOUNT_MISMATCH);
      }
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        try (PreparedStatement rtx = conn.prepareStatement(
            "INSERT INTO refund_transaction (id, tenant_id, refund_order_id, provider_refund_no, amount, status, occurred_at) "
                + "VALUES (?, ?, ?, ?, ?, 'SUCCESS', ?)")) {
          rtx.setLong(1, idGenerator.getAsLong());
          rtx.setLong(2, tenantId);
          rtx.setLong(3, refundId);
          rtx.setString(4, providerRefundNo);
          rtx.setBigDecimal(5, expectedRefundAmount);
          rtx.setTimestamp(6, Timestamp.from(now));
          rtx.executeUpdate();
        }
        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE refund_order SET status = 'SUCCESS', provider_refund_no = ?, version = version + 1 "
                + "WHERE tenant_id = ? AND id = ? AND status IN ('PENDING_APPROVAL', 'APPROVED', 'PROCESSING', 'UNKNOWN') AND version = ?")) {
          upd.setString(1, providerRefundNo);
          upd.setLong(2, tenantId);
          upd.setLong(3, refundId);
          upd.setInt(4, version);
          if (upd.executeUpdate() != 1) {
            conn.rollback();
            rolledBack = true;
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, 0L, "REFUND_ORDER", refundId, "REFUND_SUCCEEDED",
              "{\"status\":\"" + safeJson(status) + "\",\"version\":" + version + "}",
              "{\"status\":\"SUCCESS\",\"refundNo\":\"" + safeJson(refundNo)
                  + "\",\"providerRefundNo\":\"" + safeJson(providerRefundNo)
                  + "\",\"amount\":\"" + expectedRefundAmount.toPlainString() + "\"}",
              null, null, now));
        }
        conn.commit();
        committed = true;
        return Map.of("ack", "SUCCESS", "result", "SUCCESS", "refundNo", refundNo);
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

  private static String safeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private void enqueuePaymentSucceeded(
      Connection conn, long tenantId, long orderId, long aggregateVersion, String paymentNo,
      long txId, String channel, String channelTradeNo, long customerId,
      BigDecimal amount, String currency, Instant now) throws SQLException {
    long attemptId = 0L;
    String attemptNo = paymentNo + "-ATT-1";
    String paymentMethod = channel;
    long merchantConfigId = 0L;
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT id, attempt_no, payment_method, merchant_config_id FROM payment_attempt "
            + "WHERE tenant_id = ? AND payment_order_id = ? ORDER BY id DESC LIMIT 1")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, orderId);
      try (ResultSet rs = ps.executeQuery()) {
        if (rs.next()) {
          attemptId = rs.getLong("id");
          attemptNo = rs.getString("attempt_no");
          paymentMethod = rs.getString("payment_method");
          merchantConfigId = rs.getLong("merchant_config_id");
        }
      }
    }
    String providerMerchantId = "";
    String providerAppId = null;
    if (merchantConfigId > 0) {
      try (PreparedStatement ps = conn.prepareStatement(
          "SELECT merchant_id, app_id FROM tenant_payment_merchant WHERE tenant_id = ? AND id = ?")) {
        ps.setLong(1, tenantId);
        ps.setLong(2, merchantConfigId);
        try (ResultSet rs = ps.executeQuery()) {
          if (rs.next()) {
            providerMerchantId = rs.getString("merchant_id");
            providerAppId = rs.getString("app_id");
          }
        }
      }
    } else {
      Timestamp nowTs = Timestamp.from(now);
      try (PreparedStatement ps = conn.prepareStatement(
          "SELECT merchant_id, app_id FROM tenant_payment_merchant "
              + "WHERE tenant_id = ? AND channel = ? AND status = 'ACTIVE' "
              + "AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?) "
              + "ORDER BY priority ASC, id DESC LIMIT 1")) {
        ps.setLong(1, tenantId);
        ps.setString(2, channel);
        ps.setTimestamp(3, nowTs);
        ps.setTimestamp(4, nowTs);
        try (ResultSet rs = ps.executeQuery()) {
          if (rs.next()) {
            providerMerchantId = rs.getString("merchant_id");
            providerAppId = rs.getString("app_id");
          }
        }
      }
    }
    List<String> relJson = new ArrayList<>();
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT business_type, business_id, expected_amount FROM payment_business_relation "
            + "WHERE tenant_id = ? AND payment_order_id = ? ORDER BY id ASC")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, orderId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          relJson.add("{\"businessType\":\"" + escapeJson(rs.getString("business_type"))
              + "\",\"businessId\":" + rs.getLong("business_id")
              + ",\"expectedAmount\":\"" + rs.getBigDecimal("expected_amount").toPlainString() + "\"}");
        }
      }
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
    outboxStore.enqueue(conn, internalContextProvider.context(), "alop-payment", evt);
  }

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  public List<PaymentMerchantView> listMerchants(long tenantId) throws SQLException {
    List<PaymentMerchantView> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, channel, merchant_mode, merchant_id, app_id, status, effective_from, effective_to "
                 + "FROM tenant_payment_merchant WHERE tenant_id = ? ORDER BY priority ASC, id DESC")) {
      ps.setLong(1, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Timestamp effTo = rs.getTimestamp("effective_to");
          list.add(new PaymentMerchantView(
              rs.getLong("id"), rs.getString("channel"), rs.getString("merchant_mode"),
              maskMerchantId(rs.getString("merchant_id")), rs.getString("app_id"),
              rs.getString("status"), rs.getTimestamp("effective_from").toInstant(),
              effTo == null ? null : effTo.toInstant()));
        }
      }
    }
    return list;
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
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO tenant_payment_merchant (id, tenant_id, channel, merchant_mode, merchant_id, app_id, "
                 + "credential_ref, certificate_ref, status, priority, effective_from, effective_to, "
                 + "created_by, created_at, updated_at, version) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', 100, ?, ?, ?, ?, ?, 0)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, channel.trim().toUpperCase());
      ps.setString(4, merchantMode.trim().toUpperCase());
      ps.setString(5, merchantId.trim());
      ps.setString(6, appId);
      ps.setString(7, credentialRef.trim());
      ps.setString(8, certificateRef);
      ps.setTimestamp(9, Timestamp.from(effFrom));
      ps.setTimestamp(10, effectiveTo == null ? null : Timestamp.from(effectiveTo));
      ps.setLong(11, createdBy);
      ps.setTimestamp(12, Timestamp.from(now));
      ps.setTimestamp(13, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new PaymentMerchantView(
        id, channel.trim().toUpperCase(), merchantMode.trim().toUpperCase(),
        maskMerchantId(merchantId.trim()), appId, "ACTIVE", effFrom, effectiveTo);
  }

  private AttemptView insertAttempt(
      Connection conn, long tenantId, long orderId, String channel, String paymentMethod,
      Instant expireAt, Instant now) throws SQLException {
    long merchantConfigId = resolveActiveMerchantConfigId(conn, tenantId, channel, now);
    long attemptId = idGenerator.getAsLong();
    String attemptNo = "ATT-" + attemptId;
    try (PreparedStatement ps = conn.prepareStatement(
        "INSERT INTO payment_attempt (id, tenant_id, attempt_no, payment_order_id, channel, payment_method, "
            + "merchant_config_id, provider_request_no, status, expire_at, version, created_at, updated_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PREPAY_CREATED', ?, 0, ?, ?)")) {
      ps.setLong(1, attemptId);
      ps.setLong(2, tenantId);
      ps.setString(3, attemptNo);
      ps.setLong(4, orderId);
      ps.setString(5, channel);
      ps.setString(6, paymentMethod);
      ps.setLong(7, merchantConfigId);
      ps.setString(8, "PREQ-" + attemptId);
      ps.setTimestamp(9, Timestamp.from(expireAt));
      ps.setTimestamp(10, Timestamp.from(now));
      ps.setTimestamp(11, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new AttemptView(attemptNo, channel, paymentMethod, "PREPAY_CREATED", expireAt,
        Map.of("attemptNo", attemptNo, "channel", channel));
  }

  public static final ErrorDefinition ESCROW_MERCHANT_NOT_CONFIGURED =
      new ErrorDefinition("ESCROW_MERCHANT_NOT_CONFIGURED", 409, false, "未配置生效的预售监管专户商户");

  /** Fail-closed lookup ensuring escrow-flagged sales payments bind strictly to an active ESCROW merchant. */
  public long requireActiveEscrowMerchantConfigId(
      long tenantId, String channel, long escrowAccountId) throws SQLException {
    if (tenantId <= 0 || escrowAccountId <= 0 || channel == null || channel.isBlank()) {
      throw new BusinessException(ESCROW_MERCHANT_NOT_CONFIGURED);
    }
    Timestamp nowTs = Timestamp.from(clock.instant());
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id FROM tenant_payment_merchant "
                 + "WHERE tenant_id = ? AND channel = ? AND status = 'ACTIVE' "
                 + "AND account_purpose = 'ESCROW' AND escrow_account_id = ? "
                 + "AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?) "
                 + "ORDER BY priority ASC, id DESC LIMIT 1")) {
      ps.setLong(1, tenantId);
      ps.setString(2, channel.trim().toUpperCase());
      ps.setLong(3, escrowAccountId);
      ps.setTimestamp(4, nowTs);
      ps.setTimestamp(5, nowTs);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BusinessException(ESCROW_MERCHANT_NOT_CONFIGURED);
        }
        return rs.getLong("id");
      }
    }
  }

  public PaymentMerchantView createEscrowMerchant(
      long tenantId, String channel, String merchantMode, String merchantId, String appId,
      String credentialRef, String certificateRef, Instant effectiveFrom, Instant effectiveTo,
      long escrowAccountId, long createdBy) throws SQLException {
    PaymentMerchantView created = createMerchant(
        tenantId, channel, merchantMode, merchantId, appId, credentialRef, certificateRef,
        effectiveFrom, effectiveTo, createdBy);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "UPDATE tenant_payment_merchant SET account_purpose = 'ESCROW', escrow_account_id = ? "
                 + "WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, escrowAccountId);
      ps.setLong(2, tenantId);
      ps.setLong(3, created.id());
      ps.executeUpdate();
    }
    return created;
  }

  private static long resolveActiveMerchantConfigId(
      Connection conn, long tenantId, String channel, Instant now) throws SQLException {
    Timestamp nowTs = Timestamp.from(now);
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT id FROM tenant_payment_merchant "
            + "WHERE tenant_id = ? AND channel = ? AND status = 'ACTIVE' "
            + "AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?) "
            + "ORDER BY priority ASC, id DESC LIMIT 1")) {
      ps.setLong(1, tenantId);
      ps.setString(2, channel);
      ps.setTimestamp(3, nowTs);
      ps.setTimestamp(4, nowTs);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getLong("id") : 0L;
      }
    }
  }

  private static long resolveTenantIdForOrder(Connection conn, long orderId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement("SELECT tenant_id FROM payment_order WHERE id = ?")) {
      ps.setLong(1, orderId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) throw new BusinessException(PAYMENT_NOT_FOUND);
        return rs.getLong("tenant_id");
      }
    }
  }

  private void recordMismatchTask(
      Connection conn, long tenantId, String businessType, long businessId,
      String errorCode, String errorMessage, Instant now) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "INSERT INTO integration_task (id, tenant_id, task_type, business_type, business_id, status, "
            + "retry_count, last_error_code, last_error_message, manual_required, created_at, updated_at) "
            + "VALUES (?, ?, 'PAYMENT_CALLBACK_MISMATCH', ?, ?, 'OPEN', 0, ?, ?, 1, ?, ?)")) {
      ps.setLong(1, idGenerator.getAsLong());
      ps.setLong(2, tenantId);
      ps.setString(3, businessType);
      ps.setLong(4, businessId);
      ps.setString(5, errorCode);
      ps.setString(6, errorMessage);
      ps.setTimestamp(7, Timestamp.from(now));
      ps.setTimestamp(8, Timestamp.from(now));
      ps.executeUpdate();
    }
  }

  private void logCb(
      Connection conn, long tenantId, String channel, String cbType, String paymentNo,
      String bodyHash, boolean sigValid, String result, Instant now) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "INSERT INTO payment_callback_log (id, tenant_id, channel, payment_no, body_hash, signature_valid, process_result, received_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
      ps.setLong(1, idGenerator.getAsLong());
      ps.setLong(2, tenantId);
      ps.setString(3, channel);
      ps.setString(4, paymentNo);
      ps.setString(5, bodyHash != null ? bodyHash : cbType);
      ps.setInt(6, sigValid ? 1 : 0);
      ps.setString(7, result);
      ps.setTimestamp(8, Timestamp.from(now));
      ps.executeUpdate();
    }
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
}
