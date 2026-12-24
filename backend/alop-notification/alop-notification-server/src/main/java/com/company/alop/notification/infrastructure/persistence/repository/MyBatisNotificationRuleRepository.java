package com.company.alop.notification.infrastructure.persistence.repository;

import com.company.alop.notification.domain.model.NotificationRule;
import com.company.alop.notification.domain.repository.NotificationRuleRepository;
import com.company.alop.notification.domain.specification.NotificationRuleSpecification;
import com.company.alop.notification.infrastructure.persistence.converter.NotificationPersistenceConverter;
import com.company.alop.notification.infrastructure.persistence.mapper.NotificationMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-backed implementation of {@link NotificationRuleRepository}.
 */
public final class MyBatisNotificationRuleRepository implements NotificationRuleRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final Clock clock;

  public MyBatisNotificationRuleRepository(SqlSessionFactory sqlSessionFactory, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public List<NotificationRule> findByTenant(long tenantId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(NotificationMapper.class).listRules(tenantId).stream()
          .map(NotificationPersistenceConverter::toRule)
          .toList();
    }
  }

  @Override
  public List<NotificationRule> findActiveByEventType(long tenantId, String businessEventType) {
    return findByTenant(tenantId).stream()
        .filter(rule -> NotificationRuleSpecification.isSatisfiedBy(rule, tenantId, businessEventType))
        .toList();
  }

  @Override
  public void save(NotificationRule rule) {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(NotificationMapper.class).insertRule(
          rule.id(),
          rule.tenantId(),
          rule.ruleCode(),
          rule.businessEventType(),
          rule.category().name(),
          rule.recipientStrategy().name(),
          NotificationPersistenceConverter.toChannelJson(rule.channels()),
          rule.fallbackPolicy().name(),
          rule.quietHourPolicy(),
          rule.priority(),
          now,
          now);
    }
  }
}
