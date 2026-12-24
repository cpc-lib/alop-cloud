package com.company.alop.notification.infrastructure.persistence.repository;

import com.company.alop.notification.domain.repository.NotificationMessageRepository;
import com.company.alop.notification.infrastructure.persistence.mapper.NotificationMapper;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-backed implementation of {@link NotificationMessageRepository}.
 */
public final class MyBatisNotificationMessageRepository implements NotificationMessageRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisNotificationMessageRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public Optional<Long> findIdByDedupKey(long tenantId, String dedupKey) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return Optional.ofNullable(
          session.getMapper(NotificationMapper.class).findMessageIdByDedupKey(tenantId, dedupKey));
    }
  }
}
