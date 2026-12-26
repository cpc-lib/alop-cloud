package cc.ivera.alop.payment.infrastructure.persistence.repository;

import cc.ivera.alop.payment.api.enums.PaymentChannel;
import cc.ivera.alop.payment.api.enums.PaymentTransactionStatus;
import cc.ivera.alop.payment.api.enums.StatusSource;
import cc.ivera.alop.payment.domain.model.Money;
import cc.ivera.alop.payment.domain.paymenttransaction.PaymentTransaction;
import cc.ivera.alop.payment.domain.repository.PaymentTransactionRepository;
import cc.ivera.alop.payment.infrastructure.persistence.entity.PaymentTransactionRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.mapper.PaymentDomainMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

public final class MyBatisPaymentTransactionRepository implements PaymentTransactionRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisPaymentTransactionRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public Optional<PaymentTransaction> findByProviderTradeNo(PaymentChannel channel, String channelTradeNo) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      PaymentTransactionRowEntity row = session.getMapper(PaymentDomainMapper.class)
          .findPaymentTransactionByTrade(channel.name(), channelTradeNo);
      return Optional.ofNullable(row).map(this::mapRow);
    }
  }

  @Override
  public List<PaymentTransaction> listByOrder(long tenantId, long paymentOrderId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(PaymentDomainMapper.class)
          .listPaymentTransactionsByOrder(tenantId, paymentOrderId).stream()
          .map(this::mapRow)
          .toList();
    }
  }

  @Override
  public Optional<Long> findLatestSucceededTransactionId(long tenantId, long paymentOrderId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return Optional.ofNullable(
          session.getMapper(PaymentDomainMapper.class)
              .findLatestSucceededTransactionId(tenantId, paymentOrderId));
    }
  }

  @Override
  public boolean save(PaymentTransaction tx, String rawPayloadHash) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(PaymentDomainMapper.class).insertPaymentTransaction(
          tx.id(),
          tx.tenantId(),
          tx.paymentOrderId(),
          tx.attemptId(),
          tx.channel().name(),
          tx.providerMerchantId(),
          tx.providerAppId(),
          tx.channelTradeNo(),
          tx.amount().amount(),
          tx.amount().currency(),
          tx.status().name(),
          LocalDateTime.ofInstant(tx.occurredAt(), ZoneOffset.UTC),
          rawPayloadHash,
          tx.statusSource().name()) == 1;
    }
  }

  private PaymentTransaction mapRow(PaymentTransactionRowEntity row) {
    long attemptId = row.getAttemptId() == null ? 1L : row.getAttemptId();
    String merchantId = row.getProviderMerchantId();
    if (merchantId == null || merchantId.isBlank()) {
      merchantId = "merchant";
    }
    String statusRaw = row.getStatus();
    PaymentTransactionStatus status = statusRaw == null || "SUCCEEDED".equalsIgnoreCase(statusRaw)
        ? PaymentTransactionStatus.SUCCESS
        : PaymentTransactionStatus.valueOf(statusRaw.toUpperCase(Locale.ROOT));
    String sourceRaw = row.getLastStatusSource();
    StatusSource source = sourceRaw == null || sourceRaw.isBlank()
        ? StatusSource.CALLBACK
        : StatusSource.valueOf(sourceRaw.toUpperCase(Locale.ROOT));
    Instant occurredAt = row.getOccurredAt() == null ? Instant.EPOCH : row.getOccurredAt().toInstant(ZoneOffset.UTC);
    return new PaymentTransaction(
        row.getId(),
        row.getTenantId(),
        row.getPaymentOrderId(),
        attemptId,
        PaymentChannel.valueOf(row.getChannel().toUpperCase(Locale.ROOT)),
        merchantId,
        row.getProviderAppId(),
        row.getChannelTradeNo(),
        new Money(row.getAmount(), row.getCurrency()),
        status,
        occurredAt,
        source);
  }
}
