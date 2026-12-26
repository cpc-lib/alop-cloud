package cc.ivera.alop.notification.infrastructure.persistence.repository;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.notification.domain.preference.RecipientPreference;
import cc.ivera.alop.notification.domain.repository.RecipientPreferenceRepository;
import cc.ivera.alop.notification.infrastructure.persistence.converter.NotificationPersistenceConverter;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationPreferenceRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.mapper.NotificationMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-backed implementation of {@link RecipientPreferenceRepository} using optimistic CAS.
 */
public final class MyBatisRecipientPreferenceRepository implements RecipientPreferenceRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public MyBatisRecipientPreferenceRepository(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<RecipientPreference> find(long tenantId, String subjectType, long subjectId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      NotificationPreferenceRowEntity row = session.getMapper(NotificationMapper.class)
          .findPreference(tenantId, subjectType.trim().toUpperCase(), subjectId);
      if (row == null) {
        return Optional.empty();
      }
      return Optional.of(NotificationPersistenceConverter.toPreference(
          tenantId, subjectType.trim().toUpperCase(), subjectId, row));
    }
  }

  @Override
  public RecipientPreference save(RecipientPreference preference) {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      NotificationMapper mapper = session.getMapper(NotificationMapper.class);
      Integer existingVersion = mapper.findPreferenceVersion(
          preference.tenantId(), preference.subjectType(), preference.subjectId());
      if (existingVersion == null) {
        mapper.insertPreference(
            idGenerator.getAsLong(),
            preference.tenantId(),
            preference.subjectType(),
            preference.subjectId(),
            preference.marketingEmailEnabled() ? 1 : 0,
            preference.marketingSmsEnabled() ? 1 : 0,
            preference.transactionalEmailEnabled() ? 1 : 0,
            preference.transactionalSmsEnabled() ? 1 : 0,
            preference.preferredChannel().name(),
            now);
        return preference;
      }
      int updated = mapper.updatePreference(
          preference.tenantId(),
          preference.subjectType(),
          preference.subjectId(),
          existingVersion,
          preference.marketingEmailEnabled() ? 1 : 0,
          preference.marketingSmsEnabled() ? 1 : 0,
          preference.transactionalEmailEnabled() ? 1 : 0,
          preference.transactionalSmsEnabled() ? 1 : 0,
          preference.preferredChannel().name(),
          now);
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return new RecipientPreference(
          preference.tenantId(),
          preference.subjectType(),
          preference.subjectId(),
          preference.marketingEmailEnabled(),
          preference.marketingSmsEnabled(),
          preference.transactionalEmailEnabled(),
          preference.transactionalSmsEnabled(),
          preference.preferredChannel(),
          existingVersion + 1);
    }
  }
}
