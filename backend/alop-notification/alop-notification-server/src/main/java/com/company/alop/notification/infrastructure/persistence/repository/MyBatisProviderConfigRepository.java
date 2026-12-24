package com.company.alop.notification.infrastructure.persistence.repository;

import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.domain.model.NotificationProviderConfig;
import com.company.alop.notification.domain.repository.ProviderConfigRepository;
import com.company.alop.notification.infrastructure.persistence.converter.NotificationPersistenceConverter;
import com.company.alop.notification.infrastructure.persistence.mapper.NotificationMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-backed implementation of {@link ProviderConfigRepository}.
 */
public final class MyBatisProviderConfigRepository implements ProviderConfigRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final Clock clock;

  public MyBatisProviderConfigRepository(SqlSessionFactory sqlSessionFactory, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public List<NotificationProviderConfig> findByTenant(long tenantId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(NotificationMapper.class).listProviderConfigs(tenantId).stream()
          .map(NotificationPersistenceConverter::toProviderConfig)
          .toList();
    }
  }

  @Override
  public Optional<Long> findActiveProviderTenantId(NotificationChannel channel, String providerCode) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return Optional.ofNullable(session.getMapper(NotificationMapper.class)
          .findActiveProviderTenantId(channel.name(), providerCode.trim()));
    }
  }

  @Override
  public void save(NotificationProviderConfig config) {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(NotificationMapper.class).insertProviderConfig(
          config.id(),
          config.tenantId(),
          config.channel().name(),
          config.providerMode().name(),
          config.providerCode(),
          config.senderIdentity(),
          config.credentialRef(),
          config.callbackSecretRef(),
          now,
          now);
    }
  }
}
