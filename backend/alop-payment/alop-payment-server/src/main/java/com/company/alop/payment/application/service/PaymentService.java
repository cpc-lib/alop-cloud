package com.company.alop.payment.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.payment.infrastructure.persistence.mapper.PaymentMapper;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS Payment service enforcing PAY-001 (idempotent callback handling &
 * signature verification; client success is never payment truth).
 */
public class PaymentService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(32);

  public PaymentService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public PaymentService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(PaymentMapper.class),
            List.of("mapper/PaymentMapper.xml")),
        idGenerator,
        clock);
  }

  public PaymentService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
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
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    String normPaymentNo = paymentNo.trim();
    String normChannel = channel.trim();
    String normCurrency = currency.trim();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(PaymentMapper.class).insertPaymentOrderSimple(
          id, tenantId, normPaymentNo, customerId, normChannel, normCurrency, amount,
          "PENDING", idempotencyKey, now, now);
    }
    return new PaymentOrderRecord(id, tenantId, normPaymentNo, customerId, normChannel,
        normCurrency, amount, "PENDING", 0);
  }

  public Optional<PaymentOrderRecord> findByPaymentNo(long tenantId, String paymentNo) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(PaymentMapper.class)
          .findPaymentOrderSimpleByTenantAndNo(tenantId, paymentNo);
      if (row == null) {
        return Optional.empty();
      }
      return Optional.of(new PaymentOrderRecord(
          toLong(col(row, "id")), toLong(col(row, "tenant_id")), toStr(col(row, "payment_no")),
          toLong(col(row, "customer_id")), toStr(col(row, "channel")), toStr(col(row, "currency")),
          toDecimal(col(row, "amount")), toStr(col(row, "status")), toInt(col(row, "version"))));
    }
  }

  public String processCallback(
      long tenantId, String paymentNo, String channel, String channelTradeNo,
      BigDecimal amount, String currency, boolean signatureValid, String bodyHash) throws SQLException {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    if (!signatureValid) {
      logCallback(tenantId, channel, paymentNo, bodyHash, false, "REJECTED_SIGNATURE", now);
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    PaymentOrderRecord order = findByPaymentNo(tenantId, paymentNo)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> existing = session.getMapper(PaymentMapper.class)
          .findPaymentTransactionByTrade(channel.trim().toUpperCase(Locale.ROOT), channelTradeNo);
      if (existing != null) {
        long existingTenant = toLong(col(existing, "tenant_id"));
        long existingOrder = toLong(col(existing, "payment_order_id"));
        if (existingTenant != tenantId || existingOrder != order.id()) {
          throw new BusinessException(PaymentLifecycleService.PAYMENT_PROVIDER_TRADE_CONFLICT);
        }
        logCallback(tenantId, channel, paymentNo, bodyHash, true, "IDEMPOTENT_REPLAY", now);
        return "IDEMPOTENT_REPLAY";
      }
    }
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
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        PaymentMapper mapper = session.getMapper(PaymentMapper.class);
        mapper.insertPaymentTransaction(
            idGenerator.getAsLong(), tenantId, order.id(), channel, channelTradeNo,
            order.amount(), order.currency().trim().toUpperCase(), now, bodyHash);
        int updated = mapper.markPaymentOrderSucceededSimple(tenantId, order.id(), order.version(), now);
        if (updated != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        session.commit();
        committed = true;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
    logCallback(tenantId, channel, paymentNo, bodyHash, true, "SUCCEEDED", now);
    return "SUCCEEDED";
  }

  private void logCallback(
      long tenantId, String channel, String paymentNo, String bodyHash,
      boolean sigValid, String result, LocalDateTime now) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(PaymentMapper.class).insertCallbackLog(
          idGenerator.getAsLong(), tenantId, channel, paymentNo, bodyHash, sigValid ? 1 : 0, result, now);
    }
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
}
