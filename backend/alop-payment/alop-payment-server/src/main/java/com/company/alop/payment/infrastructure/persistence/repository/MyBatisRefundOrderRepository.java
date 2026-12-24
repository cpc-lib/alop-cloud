package com.company.alop.payment.infrastructure.persistence.repository;

import com.company.alop.payment.api.enums.RefundOrderStatus;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.refund.RefundOrder;
import com.company.alop.payment.domain.refund.RefundTransaction;
import com.company.alop.payment.domain.repository.RefundOrderRepository;
import com.company.alop.payment.infrastructure.persistence.mapper.PaymentDomainMapper;
import java.math.BigDecimal;
import java.sql.Timestamp;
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

public final class MyBatisRefundOrderRepository implements RefundOrderRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisRefundOrderRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public Optional<RefundOrder> findByTenantAndRefundNo(long tenantId, String refundNo) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(PaymentDomainMapper.class)
          .findRefundOrderByTenantAndNo(tenantId, refundNo);
      return Optional.ofNullable(row).map(this::mapRow);
    }
  }

  @Override
  public Optional<RefundOrder> findByRefundNoGlobally(String refundNo) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(PaymentDomainMapper.class)
          .findRefundOrderByNo(refundNo);
      return Optional.ofNullable(row).map(this::mapRow);
    }
  }

  @Override
  public BigDecimal sumActiveRefundAmount(long tenantId, long paymentOrderId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      BigDecimal sum = session.getMapper(PaymentDomainMapper.class)
          .sumActiveRefundAmount(tenantId, paymentOrderId);
      return sum == null ? BigDecimal.ZERO : sum;
    }
  }

  @Override
  public List<RefundOrder> findUnknownRefunds(int limit) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(PaymentDomainMapper.class).listUnknownRefundOrders(limit).stream()
          .map(this::mapRow)
          .toList();
    }
  }

  @Override
  public boolean saveNew(RefundOrder refundOrder, String refundNo, long originalTransactionId) {
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    LocalDateTime unknownSince = refundOrder.unknownSince() == null
        ? null
        : LocalDateTime.ofInstant(refundOrder.unknownSince(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(PaymentDomainMapper.class).insertRefundOrder(
          refundOrder.id(),
          refundOrder.tenantId(),
          refundNo,
          refundOrder.paymentOrderId(),
          originalTransactionId,
          refundOrder.amount().amount(),
          refundOrder.reason(),
          refundOrder.refundReservationId(),
          refundOrder.status().name(),
          unknownSince,
          now,
          now) == 1;
    }
  }

  @Override
  public boolean markSucceeded(RefundOrder refundOrder, String providerRefundNo, int expectedVersion) {
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(PaymentDomainMapper.class).markRefundOrderSucceeded(
          refundOrder.tenantId(), refundOrder.id(), providerRefundNo, expectedVersion, now, now) == 1;
    }
  }

  @Override
  public boolean markUnknownFailed(long tenantId, long refundId, int expectedVersion) {
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(PaymentDomainMapper.class).markUnknownRefundOrderFailed(
          tenantId, refundId, expectedVersion, now, now) == 1;
    }
  }

  @Override
  public boolean saveRefundTransaction(RefundTransaction tx) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(PaymentDomainMapper.class).insertRefundTransaction(
          tx.id(),
          tx.tenantId(),
          tx.refundOrderId(),
          tx.channel().name(),
          tx.merchantConfigId(),
          tx.providerRefundNo(),
          tx.amount().amount(),
          LocalDateTime.ofInstant(tx.occurredAt(), ZoneOffset.UTC)) == 1;
    }
  }

  private RefundOrder mapRow(Map<String, Object> row) {
    String currency = toStr(col(row, "currency"));
    if (currency == null || currency.isBlank()) {
      currency = "CNY";
    }
    String reason = toStr(col(row, "reason"));
    if (reason == null || reason.isBlank()) {
      reason = toStr(col(row, "refund_no"));
    }
    String statusRaw = toStr(col(row, "status"));
    RefundOrderStatus status = statusRaw == null || statusRaw.isBlank()
        ? RefundOrderStatus.DRAFT
        : ("SUCCEEDED".equalsIgnoreCase(statusRaw)
            ? RefundOrderStatus.SUCCESS
            : RefundOrderStatus.valueOf(statusRaw.toUpperCase(Locale.ROOT)));
    return RefundOrder.rehydrate(
        toLong(col(row, "tenant_id")),
        toLong(col(row, "id")),
        toLong(col(row, "payment_order_id")),
        new Money(toDecimal(col(row, "refund_amount")), currency),
        reason,
        status,
        toStr(col(row, "refund_reservation_id")),
        toNullableInstant(col(row, "unknown_since")));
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
