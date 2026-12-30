package cc.ivera.alop.payment.infrastructure.persistence.repository;

import cc.ivera.alop.payment.api.enums.PaymentOrderStatus;
import cc.ivera.alop.payment.api.enums.PaymentScene;
import cc.ivera.alop.payment.domain.model.Money;
import cc.ivera.alop.payment.domain.paymentorder.PaymentOrder;
import cc.ivera.alop.payment.domain.repository.PaymentOrderRepository;
import cc.ivera.alop.payment.infrastructure.persistence.entity.PaymentOrderRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.mapper.PaymentDomainMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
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
      PaymentOrderRowEntity row = session.getMapper(PaymentDomainMapper.class)
          .findPaymentOrderByTenantAndNo(tenantId, paymentNo);
      return Optional.ofNullable(row).map(this::mapRow);
    }
  }

  @Override
  public Optional<PaymentOrder> findByPaymentNoGlobally(String paymentNo) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      PaymentOrderRowEntity row = session.getMapper(PaymentDomainMapper.class)
          .findPaymentOrderByNo(paymentNo);
      return Optional.ofNullable(row).map(this::mapRow);
    }
  }

  @Override
  public Optional<PaymentOrder> findById(long tenantId, long paymentOrderId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      PaymentOrderRowEntity row = session.getMapper(PaymentDomainMapper.class)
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

  private PaymentOrder mapRow(PaymentOrderRowEntity row) {
    String sceneRaw = row.getPaymentScene();
    PaymentScene scene = sceneRaw == null || sceneRaw.isBlank()
        ? PaymentScene.RECEIVABLE_PAYMENT
        : PaymentScene.valueOf(sceneRaw.toUpperCase(Locale.ROOT));
    Instant expireAt = row.getExpireAt() == null
        ? clock.instant().plusSeconds(1800)
        : row.getExpireAt().toInstant(ZoneOffset.UTC);
    String statusRaw = row.getStatus();
    PaymentOrderStatus status = statusRaw == null || statusRaw.isBlank()
        ? PaymentOrderStatus.CREATED
        : parseStatus(statusRaw);
    Instant paidAt = row.getPaidAt() == null ? null : row.getPaidAt().toInstant(ZoneOffset.UTC);
    return PaymentOrder.rehydrate(
        row.getId(), row.getTenantId(), row.getPaymentNo(), row.getCustomerId(),
        scene, new Money(row.getAmount(), row.getCurrency()), expireAt, status, paidAt,
        row.getVersion() == null ? 0 : row.getVersion());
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
}
