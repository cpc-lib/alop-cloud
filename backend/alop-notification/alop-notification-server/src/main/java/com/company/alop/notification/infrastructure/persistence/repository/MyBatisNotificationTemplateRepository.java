package com.company.alop.notification.infrastructure.persistence.repository;

import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.domain.repository.NotificationTemplateRepository;
import com.company.alop.notification.domain.template.NotificationTemplate;
import com.company.alop.notification.infrastructure.persistence.converter.NotificationPersistenceConverter;
import com.company.alop.notification.infrastructure.persistence.mapper.NotificationMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-backed implementation of {@link NotificationTemplateRepository}.
 */
public final class MyBatisNotificationTemplateRepository implements NotificationTemplateRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final Clock clock;

  public MyBatisNotificationTemplateRepository(SqlSessionFactory sqlSessionFactory, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<NotificationTemplate> findLatestActive(
      long tenantId, String templateCode, NotificationChannel channel) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(NotificationMapper.class)
          .findLatestActiveTemplate(tenantId, templateCode.trim(), channel.name());
      if (row == null) {
        return Optional.empty();
      }
      return Optional.of(NotificationPersistenceConverter.toTemplate(tenantId, templateCode.trim(), channel, row));
    }
  }

  @Override
  public int nextVersionNo(long tenantId, String templateCode, NotificationChannel channel) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(NotificationMapper.class)
          .nextTemplateVersion(tenantId, templateCode.trim(), channel.name());
    }
  }

  @Override
  public void save(NotificationTemplate template) {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(NotificationMapper.class).insertTemplate(
          template.id(),
          template.tenantId(),
          template.templateCode(),
          template.channel().name(),
          template.category().name(),
          template.versionNo(),
          template.subjectTemplate(),
          template.bodyTemplate(),
          template.plainTextTemplate(),
          template.providerTemplateRef(),
          now);
    }
  }
}
