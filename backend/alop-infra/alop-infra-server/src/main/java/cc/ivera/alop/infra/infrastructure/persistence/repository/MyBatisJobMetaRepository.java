package cc.ivera.alop.infra.infrastructure.persistence.repository;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.infra.domain.jobmeta.JobMeta;
import cc.ivera.alop.infra.domain.repository.JobMetaRepository;
import cc.ivera.alop.infra.infrastructure.persistence.converter.InfraEntityConverter;
import cc.ivera.alop.infra.infrastructure.persistence.entity.JobMetaEntity;
import cc.ivera.alop.infra.infrastructure.persistence.entity.JobMetaRowEntity;
import cc.ivera.alop.infra.infrastructure.persistence.mapper.InfraDomainMapper;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Tenant-scoped MyBatis-Plus XML {@link JobMetaRepository} with optimistic version CAS checks.
 */
public class MyBatisJobMetaRepository implements JobMetaRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisJobMetaRepository(DataSource dataSource) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(InfraDomainMapper.class),
        List.of("mapper/InfraDomainMapper.xml")));
  }

  public MyBatisJobMetaRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public JobMeta save(JobMeta jobMeta, Integer expectedVersion) {
    Objects.requireNonNull(jobMeta, "jobMeta must not be null");
    JobMetaEntity entity = InfraEntityConverter.toEntity(jobMeta);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      InfraDomainMapper mapper = session.getMapper(InfraDomainMapper.class);
      if (expectedVersion == null) {
        try {
          mapper.insertJobMeta(
              entity.id(),
              entity.tenantId(),
              entity.jobName(),
              entity.cronExpression(),
              entity.ownerService(),
              entity.status(),
              entity.lastRunAt(),
              entity.lastRunStatus(),
              entity.nextRunAt(),
              entity.version(),
              entity.updatedAt());
          session.commit();
          return InfraEntityConverter.toDomain(entity);
        } catch (PersistenceException ex) {
          session.rollback();
          if (InfraRowMapper.isDuplicateKey(ex)) {
            throw new BusinessException(CommonErrors.IDEMPOTENCY_KEY_CONFLICT);
          }
          throw ex;
        }
      }

      int updated = mapper.updateJobMetaCas(
          entity.tenantId(),
          entity.jobName(),
          expectedVersion,
          entity.cronExpression(),
          entity.status(),
          entity.lastRunAt(),
          entity.lastRunStatus(),
          entity.nextRunAt(),
          entity.updatedAt());
      if (updated != 1) {
        session.rollback();
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      JobMetaRowEntity saved = mapper.findJobMetaByName(entity.tenantId(), entity.jobName());
      session.commit();
      if (saved == null) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return InfraEntityConverter.toDomain(InfraRowMapper.toJobMetaEntity(saved));
    }
  }

  @Override
  public Optional<JobMeta> findByName(long tenantId, String jobName) {
    if (tenantId <= 0 || jobName == null || jobName.isBlank()) {
      return Optional.empty();
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      JobMetaRowEntity row = session.getMapper(InfraDomainMapper.class).findJobMetaByName(tenantId, jobName.trim());
      return row == null
          ? Optional.empty()
          : Optional.of(InfraEntityConverter.toDomain(InfraRowMapper.toJobMetaEntity(row)));
    }
  }

  @Override
  public List<JobMeta> listByTenant(long tenantId) {
    if (tenantId <= 0) {
      return List.of();
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(InfraDomainMapper.class).listJobMeta(tenantId).stream()
          .map(InfraRowMapper::toJobMetaEntity)
          .map(InfraEntityConverter::toDomain)
          .toList();
    }
  }
}
