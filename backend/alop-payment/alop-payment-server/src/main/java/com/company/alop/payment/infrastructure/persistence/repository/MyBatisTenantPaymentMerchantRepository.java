package com.company.alop.payment.infrastructure.persistence.repository;

import com.company.alop.payment.api.enums.MerchantMode;
import com.company.alop.payment.api.enums.MerchantStatus;
import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import com.company.alop.payment.domain.model.MerchantIdentity;
import com.company.alop.payment.domain.repository.TenantPaymentMerchantRepository;
import com.company.alop.payment.infrastructure.persistence.mapper.PaymentDomainMapper;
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

public final class MyBatisTenantPaymentMerchantRepository implements TenantPaymentMerchantRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisTenantPaymentMerchantRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public List<TenantPaymentMerchant> listByTenant(long tenantId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(PaymentDomainMapper.class).listMerchantsByTenant(tenantId).stream()
          .map(this::mapRow)
          .toList();
    }
  }

  @Override
  public Optional<TenantPaymentMerchant> findByTenantAndId(long tenantId, long merchantConfigId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(PaymentDomainMapper.class)
          .findMerchantByTenantAndId(tenantId, merchantConfigId);
      return Optional.ofNullable(row).map(this::mapRow);
    }
  }

  @Override
  public Optional<TenantPaymentMerchant> findActiveMerchant(long tenantId, PaymentChannel channel, Instant now) {
    LocalDateTime ts = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(PaymentDomainMapper.class)
          .findActiveMerchant(tenantId, channel.name(), ts);
      return Optional.ofNullable(row).map(this::mapRow);
    }
  }

  @Override
  public boolean saveNew(TenantPaymentMerchant merchant, String certificateRef, long createdBy) {
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(PaymentDomainMapper.class).insertMerchant(
          merchant.id(),
          merchant.tenantId(),
          merchant.channel().name(),
          merchant.merchantMode().name(),
          merchant.identity().merchantId(),
          merchant.identity().appId(),
          merchant.credentialRef(),
          certificateRef,
          merchant.status().name(),
          100,
          LocalDateTime.ofInstant(merchant.effectiveFrom(), ZoneOffset.UTC),
          merchant.effectiveTo() == null ? null : LocalDateTime.ofInstant(merchant.effectiveTo(), ZoneOffset.UTC),
          createdBy,
          now,
          now) == 1;
    }
  }

  private TenantPaymentMerchant mapRow(Map<String, Object> row) {
    return new TenantPaymentMerchant(
        toLong(col(row, "id")),
        toLong(col(row, "tenant_id")),
        PaymentChannel.valueOf(toStr(col(row, "channel")).toUpperCase(Locale.ROOT)),
        MerchantMode.valueOf(toStr(col(row, "merchant_mode")).toUpperCase(Locale.ROOT)),
        new MerchantIdentity(toStr(col(row, "merchant_id")), toStr(col(row, "app_id"))),
        toStr(col(row, "credential_ref")),
        MerchantStatus.valueOf(toStr(col(row, "status")).toUpperCase(Locale.ROOT)),
        toInstant(col(row, "effective_from")),
        toNullableInstant(col(row, "effective_to")));
  }

  private static Object col(Map<String, Object> row, String name) {
    if (row.containsKey(name)) return row.get(name);
    String upper = name.toUpperCase(Locale.ROOT);
    return row.containsKey(upper) ? row.get(upper) : row.get(name.toLowerCase(Locale.ROOT));
  }

  private static long toLong(Object val) {
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static Instant toInstant(Object val) {
    Instant instant = toNullableInstant(val);
    return instant == null ? Instant.EPOCH : instant;
  }

  private static Instant toNullableInstant(Object val) {
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    if (val instanceof Timestamp ts) return ts.toLocalDateTime().toInstant(ZoneOffset.UTC);
    if (val instanceof Instant instant) return instant;
    return null;
  }
}
