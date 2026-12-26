package cc.ivera.alop.payment.infrastructure.persistence.repository;

import cc.ivera.alop.payment.api.enums.RefundOrderStatus;
import cc.ivera.alop.payment.domain.model.Money;
import cc.ivera.alop.payment.domain.refund.RefundOrder;
import cc.ivera.alop.payment.domain.refund.RefundTransaction;
import cc.ivera.alop.payment.domain.repository.RefundOrderRepository;
import cc.ivera.alop.payment.infrastructure.persistence.entity.RefundOrderRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.mapper.PaymentDomainMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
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
      RefundOrderRowEntity row = session.getMapper(PaymentDomainMapper.class)
          .findRefundOrderByTenantAndNo(tenantId, refundNo);
      return Optional.ofNullable(row).map(this::mapRow);
    }
  }

  @Override
  public Optional<RefundOrder> findByRefundNoGlobally(String refundNo) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      RefundOrderRowEntity row = session.getMapper(PaymentDomainMapper.class)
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

  private RefundOrder mapRow(RefundOrderRowEntity row) {
    String currency = row.getCurrency();
    if (currency == null || currency.isBlank()) {
      currency = "CNY";
    }
    String reason = row.getReason();
    if (reason == null || reason.isBlank()) {
      reason = row.getRefundNo();
    }
    String statusRaw = row.getStatus();
    RefundOrderStatus status = statusRaw == null || statusRaw.isBlank()
        ? RefundOrderStatus.DRAFT
        : ("SUCCEEDED".equalsIgnoreCase(statusRaw)
            ? RefundOrderStatus.SUCCESS
            : RefundOrderStatus.valueOf(statusRaw.toUpperCase(Locale.ROOT)));
    Instant unknownSince = row.getUnknownSince() == null ? null : row.getUnknownSince().toInstant(ZoneOffset.UTC);
    return RefundOrder.rehydrate(
        row.getTenantId(),
        row.getId(),
        row.getPaymentOrderId(),
        new Money(row.getRefundAmount(), currency),
        reason,
        status,
        row.getRefundReservationId(),
        unknownSince);
  }
}
