package com.company.alop.payment.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free, optimistic-CAS Payment service enforcing PAY-001 (idempotent callback handling &
 * signature verification; client success is never payment truth).
 */
public class PaymentService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(32);

  public PaymentService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public PaymentService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record PaymentOrderRecord(
      long id, long tenantId, String paymentNo, long customerId, String channel,
      String currency, BigDecimal amount, String status, int version) {}

  public PaymentOrderRecord createOrder(
      long tenantId, String paymentNo, long customerId, String channel,
      String currency, BigDecimal amount, String idempotencyKey) throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO payment_order (id, tenant_id, payment_no, customer_id, channel, currency, amount, "
                 + "status, idempotency_key, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, paymentNo.trim());
      ps.setLong(4, customerId);
      ps.setString(5, channel.trim());
      ps.setString(6, currency.trim());
      ps.setBigDecimal(7, amount);
      ps.setString(8, idempotencyKey);
      ps.setTimestamp(9, Timestamp.from(now));
      ps.setTimestamp(10, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new PaymentOrderRecord(id, tenantId, paymentNo.trim(), customerId, channel.trim(),
        currency.trim(), amount, "PENDING", 0);
  }

  public Optional<PaymentOrderRecord> findByPaymentNo(long tenantId, String paymentNo) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, payment_no, customer_id, channel, currency, amount, status, version "
                 + "FROM payment_order WHERE tenant_id = ? AND payment_no = ?")) {
      ps.setLong(1, tenantId);
      ps.setString(2, paymentNo);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(new PaymentOrderRecord(
            rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("payment_no"),
            rs.getLong("customer_id"), rs.getString("channel"), rs.getString("currency"),
            rs.getBigDecimal("amount"), rs.getString("status"), rs.getInt("version")))
            : Optional.empty();
      }
    }
  }

  public String processCallback(
      long tenantId, String paymentNo, String channel, String channelTradeNo,
      BigDecimal amount, String currency, boolean signatureValid, String bodyHash) throws SQLException {
    Instant now = clock.instant();
    if (!signatureValid) {
      logCallback(tenantId, channel, paymentNo, bodyHash, false, "REJECTED_SIGNATURE", now);
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    PaymentOrderRecord order = findByPaymentNo(tenantId, paymentNo)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    if ("SUCCEEDED".equals(order.status())) {
      logCallback(tenantId, channel, paymentNo, bodyHash, true, "IDEMPOTENT_REPLAY", now);
      return "IDEMPOTENT_REPLAY";
    }
    if (amount == null || order.amount() == null || order.amount().compareTo(amount) != 0) {
      logCallback(tenantId, channel, paymentNo, bodyHash, true, "REJECTED_AMOUNT_MISMATCH", now);
      throw new BusinessException(PaymentLifecycleService.PAYMENT_AMOUNT_MISMATCH);
    }
    String normCurrency = currency == null ? "" : currency.trim().toUpperCase();
    if (order.currency() == null || normCurrency.isEmpty() || !order.currency().trim().equalsIgnoreCase(normCurrency)) {
      logCallback(tenantId, channel, paymentNo, bodyHash, true, "REJECTED_CURRENCY_MISMATCH", now);
      throw new BusinessException(PaymentLifecycleService.PAYMENT_CURRENCY_MISMATCH);
    }
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO payment_transaction (id, tenant_id, payment_order_id, channel, channel_trade_no, "
                + "transaction_type, amount, currency, status, occurred_at, raw_payload_hash) "
                + "VALUES (?, ?, ?, ?, ?, 'PAY', ?, ?, 'SUCCEEDED', ?, ?)")) {
          ps.setLong(1, idGenerator.getAsLong());
          ps.setLong(2, tenantId);
          ps.setLong(3, order.id());
          ps.setString(4, channel);
          ps.setString(5, channelTradeNo);
          ps.setBigDecimal(6, order.amount());
          ps.setString(7, order.currency().trim().toUpperCase());
          ps.setTimestamp(8, Timestamp.from(now));
          ps.setString(9, bodyHash);
          ps.executeUpdate();
        }
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE payment_order SET status = 'SUCCEEDED', version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND status IN ('PENDING', 'UNKNOWN') AND version = ?")) {
          ps.setTimestamp(1, Timestamp.from(now));
          ps.setLong(2, tenantId);
          ps.setLong(3, order.id());
          ps.setInt(4, order.version());
          updated = ps.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          rolledBack = true;
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        conn.commit();
        committed = true;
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
    logCallback(tenantId, channel, paymentNo, bodyHash, true, "SUCCEEDED", now);
    return "SUCCEEDED";
  }

  private void logCallback(
      long tenantId, String channel, String paymentNo, String bodyHash,
      boolean sigValid, String result, Instant now) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO payment_callback_log (id, tenant_id, channel, payment_no, body_hash, signature_valid, process_result, received_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
      ps.setLong(1, idGenerator.getAsLong());
      ps.setLong(2, tenantId);
      ps.setString(3, channel);
      ps.setString(4, paymentNo);
      ps.setString(5, bodyHash);
      ps.setInt(6, sigValid ? 1 : 0);
      ps.setString(7, result);
      ps.setTimestamp(8, Timestamp.from(now));
      ps.executeUpdate();
    }
  }
}
