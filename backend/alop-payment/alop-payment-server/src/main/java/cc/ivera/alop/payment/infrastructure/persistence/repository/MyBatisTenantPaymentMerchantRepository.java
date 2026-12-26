package cc.ivera.alop.payment.infrastructure.persistence.repository;

import cc.ivera.alop.payment.api.enums.MerchantMode;
import cc.ivera.alop.payment.api.enums.MerchantStatus;
import cc.ivera.alop.payment.api.enums.PaymentChannel;
import cc.ivera.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import cc.ivera.alop.payment.domain.model.MerchantIdentity;
import cc.ivera.alop.payment.domain.repository.TenantPaymentMerchantRepository;
import cc.ivera.alop.payment.infrastructure.persistence.entity.TenantPaymentMerchantRowEntity;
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
      TenantPaymentMerchantRowEntity row = session.getMapper(PaymentDomainMapper.class)
          .findMerchantByTenantAndId(tenantId, merchantConfigId);
      return Optional.ofNullable(row).map(this::mapRow);
    }
  }

  @Override
  public Optional<TenantPaymentMerchant> findActiveMerchant(long tenantId, PaymentChannel channel, Instant now) {
    LocalDateTime ts = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      TenantPaymentMerchantRowEntity row = session.getMapper(PaymentDomainMapper.class)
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

  private TenantPaymentMerchant mapRow(TenantPaymentMerchantRowEntity row) {
    Instant effectiveFrom = row.getEffectiveFrom() == null ? Instant.EPOCH : row.getEffectiveFrom().toInstant(ZoneOffset.UTC);
    Instant effectiveTo = row.getEffectiveTo() == null ? null : row.getEffectiveTo().toInstant(ZoneOffset.UTC);
    return new TenantPaymentMerchant(
        row.getId(),
        row.getTenantId(),
        PaymentChannel.valueOf(row.getChannel().toUpperCase(Locale.ROOT)),
        MerchantMode.valueOf(row.getMerchantMode().toUpperCase(Locale.ROOT)),
        new MerchantIdentity(row.getMerchantId(), row.getAppId()),
        row.getCredentialRef(),
        MerchantStatus.valueOf(row.getStatus().toUpperCase(Locale.ROOT)),
        effectiveFrom,
        effectiveTo);
  }
}
