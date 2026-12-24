package com.company.alop.payment.infrastructure.persistence.repository;

import com.company.alop.payment.api.enums.PaymentOrderStatus;
import com.company.alop.payment.api.enums.PaymentScene;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.repository.PaymentOrderRepository;
import com.company.alop.payment.infrastructure.persistence.mapper.PaymentDomainMapper;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Optimistic-CAS MyBatis repository for {@link PaymentOrder}.
 * Backed by {@link PaymentDomainMapper} XML SQL.
 * Never uses {@code SELECT ... FOR UPDATE} or {@code LOCK IN SHARE MODE}.
 */
public final class MyBatisPaymentOrderRepository implements PaymentOrderRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final Clock clock;

  public MyBatisPaymentOrderRepository(SqlSessionFactory sqlSessionFactory, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<PaymentOrder> findByTenantAndPaymentNo(long tenantId, String paymentNo) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(PaymentDomainMapper.class)
          .findPaymentOrderByTenantAndNo(tenantId, paymentNo);
      return Optional.ofNullable(row).map(this::mapRow);
    }
  }

  @Override
  public Optional<PaymentOrder> findByPaymentNoGlobally(String paymentNo) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(PaymentDomainMapper.class)
          .findPaymentOrderByNo(paymentNo);
      return Optional.ofNullable(row).map(this::mapRow);
    }
  }

  @Override
  public Optional<PaymentOrder> findById(long tenantId, long paymentOrderId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(PaymentDomainMapper.class)
          .findPaymentOrderById(tenantId, paymentOrderId);
      return Optional.ofNullable(row).map(this::mapRow);
    }
  }

  @Override
  public List<PaymentOrder> findUnknownOrders(int limit) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(PaymentDomainMapper.class).listUnknownPaymentOrders(limit).stream()
          .map(this::mapRow)
          .toList();
    }
  }

  @Override
  public boolean saveNew(PaymentOrder order, String channel, String idempotencyKey) {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(PaymentDomainMapper.class).insertPaymentOrder(
          order.id(),
          order.tenantId(),
          order.paymentNo(),
          order.customerId(),
          order.paymentScene().name(),
          channel,
          order.amount().currency(),
          order.amount().amount(),
          order.status().name(),
          LocalDateTime.ofInstant(order.expireAt(), ZoneOffset.UTC),
          idempotencyKey,
          now,
          now) == 1;
    }
  }

  @Override
  public boolean updateStatusWithVersion(PaymentOrder order, int expectedVersion) {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    Long paidTransactionId = order.paidTransaction() == null ? null : order.paidTransaction().id();
    LocalDateTime paidAt = order.paidAt() == null
        ? (order.status() == PaymentOrderStatus.SUCCESS ? now : null)
        : LocalDateTime.ofInstant(order.paidAt(), ZoneOffset.UTC);
    LocalDateTime closedAt = order.status() == PaymentOrderStatus.CLOSED ? now : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(PaymentDomainMapper.class).updatePaymentOrderStatusWithVersion(
          order.tenantId(),
          order.id(),
          order.status().name(),
          paidTransactionId,
          paidAt,
          closedAt,
          expectedVersion,
          now) == 1;
    }
  }

  private PaymentOrder mapRow(Map<String, Object> row) {
    long id = toLong(col(row, "id"));
    long tenantId = toLong(col(row, "tenant_id"));
    String paymentNo = toStr(col(row, "payment_no"));
    long customerId = toLong(col(row, "customer_id"));
    String sceneRaw = toStr(col(row, "payment_scene"));
    PaymentScene scene = sceneRaw == null || sceneRaw.isBlank()
        ? PaymentScene.RECEIVABLE_PAYMENT
        : PaymentScene.valueOf(sceneRaw.toUpperCase(Locale.ROOT));
    BigDecimal amount = toDecimal(col(row, "amount"));
    String currency = toStr(col(row, "currency"));
    Instant expireAt = toNullableInstant(col(row, "expire_at"));
    if (expireAt == null) {
      expireAt = clock.instant().plusSeconds(1800);
    }
    String statusRaw = toStr(col(row, "status"));
    PaymentOrderStatus status = statusRaw == null || statusRaw.isBlank()
        ? PaymentOrderStatus.CREATED
        : parseStatus(statusRaw);
    Instant paidAt = toNullableInstant(col(row, "paid_at"));
    return PaymentOrder.rehydrate(
        id, tenantId, paymentNo, customerId, scene, new Money(amount, currency), expireAt, status, paidAt);
  }

  private static PaymentOrderStatus parseStatus(String raw) {
    String normalized = raw.toUpperCase(Locale.ROOT);
    if ("SUCCEEDED".equals(normalized)) {
      return PaymentOrderStatus.SUCCESS;
    }
    if ("PENDING".equals(normalized) || "UNKNOWN".equals(normalized)) {
      return PaymentOrderStatus.PAYING;
    }
    return PaymentOrderStatus.valueOf(normalized);
  }

  private static Object col(Map<String, Object> row, String name) {
    if (row.containsKey(name)) return row.get(name);
    String upper = name.toUpperCase(Locale.ROOT);
    return row.containsKey(upper) ? row.get(upper) : row.get(name.toLowerCase(Locale.ROOT));
  }

  private static long toLong(Object val) {
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static BigDecimal toDecimal(Object val) {
    return val instanceof BigDecimal bd ? bd : new BigDecimal(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static Instant toNullableInstant(Object val) {
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    if (val instanceof Timestamp ts) return ts.toLocalDateTime().toInstant(ZoneOffset.UTC);
    if (val instanceof Instant instant) return instant;
    return null;
  }
}
