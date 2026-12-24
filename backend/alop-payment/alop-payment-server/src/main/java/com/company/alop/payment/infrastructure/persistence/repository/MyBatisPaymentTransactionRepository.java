package com.company.alop.payment.infrastructure.persistence.repository;

import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentTransactionStatus;
import com.company.alop.payment.api.enums.StatusSource;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.paymenttransaction.PaymentTransaction;
import com.company.alop.payment.domain.repository.PaymentTransactionRepository;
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

public final class MyBatisPaymentTransactionRepository implements PaymentTransactionRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisPaymentTransactionRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public Optional<PaymentTransaction> findByProviderTradeNo(PaymentChannel channel, String channelTradeNo) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(PaymentDomainMapper.class)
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

  private PaymentTransaction mapRow(Map<String, Object> row) {
    Object attemptRaw = col(row, "attempt_id");
    long attemptId = attemptRaw == null ? 1L : toLong(attemptRaw);
    String merchantId = toStr(col(row, "provider_merchant_id"));
    if (merchantId == null || merchantId.isBlank()) {
      merchantId = "merchant";
    }
    String statusRaw = toStr(col(row, "status"));
    PaymentTransactionStatus status = statusRaw == null || "SUCCEEDED".equalsIgnoreCase(statusRaw)
        ? PaymentTransactionStatus.SUCCESS
        : PaymentTransactionStatus.valueOf(statusRaw.toUpperCase(Locale.ROOT));
    String sourceRaw = toStr(col(row, "last_status_source"));
    StatusSource source = sourceRaw == null || sourceRaw.isBlank()
        ? StatusSource.CALLBACK
        : StatusSource.valueOf(sourceRaw.toUpperCase(Locale.ROOT));
    return new PaymentTransaction(
        toLong(col(row, "id")),
        toLong(col(row, "tenant_id")),
        toLong(col(row, "payment_order_id")),
        attemptId,
        PaymentChannel.valueOf(toStr(col(row, "channel")).toUpperCase(Locale.ROOT)),
        merchantId,
        toStr(col(row, "provider_app_id")),
        toStr(col(row, "channel_trade_no")),
        new Money(toDecimal(col(row, "amount")), toStr(col(row, "currency"))),
        status,
        toInstant(col(row, "occurred_at")),
        source);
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

  private static Instant toInstant(Object val) {
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    if (val instanceof Timestamp ts) return ts.toLocalDateTime().toInstant(ZoneOffset.UTC);
    if (val instanceof Instant instant) return instant;
    return Instant.EPOCH;
  }
}
