package cc.ivera.alop.infra.infrastructure.persistence.repository;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.infra.api.enums.IntegrationTaskStatus;
import cc.ivera.alop.infra.domain.integrationtask.IntegrationTask;
import cc.ivera.alop.infra.domain.repository.IntegrationTaskRepository;
import cc.ivera.alop.infra.infrastructure.persistence.converter.InfraEntityConverter;
import cc.ivera.alop.infra.infrastructure.persistence.entity.IntegrationTaskEntity;
import cc.ivera.alop.infra.infrastructure.persistence.entity.IntegrationTaskRowEntity;
import cc.ivera.alop.infra.infrastructure.persistence.mapper.InfraDomainMapper;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Tenant-scoped MyBatis-Plus XML {@link IntegrationTaskRepository} with optimistic version CAS checks.
 */
public class MyBatisIntegrationTaskRepository implements IntegrationTaskRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisIntegrationTaskRepository(DataSource dataSource) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(InfraDomainMapper.class),
        List.of("mapper/InfraDomainMapper.xml")));
  }

  public MyBatisIntegrationTaskRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public IntegrationTask save(IntegrationTask task, Integer expectedVersion) {
    Objects.requireNonNull(task, "task must not be null");
    IntegrationTaskEntity entity = InfraEntityConverter.toEntity(task);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      InfraDomainMapper mapper = session.getMapper(InfraDomainMapper.class);
      if (expectedVersion == null) {
        try {
          mapper.insertIntegrationTask(
              entity.id(),
              entity.tenantId(),
              entity.taskType(),
              entity.businessRef(),
              entity.status(),
              entity.retryCount(),
              entity.maxRetries(),
              entity.nextRetryAt(),
              entity.lastErrorCode(),
              entity.lastErrorMessage(),
              entity.ownerId(),
              entity.resolutionNote(),
              entity.version(),
              entity.createdAt(),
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

      int updated = mapper.updateIntegrationTaskCas(
          entity.tenantId(),
          entity.id(),
          expectedVersion,
          entity.status(),
          entity.retryCount(),
          entity.nextRetryAt(),
          entity.lastErrorCode(),
          entity.lastErrorMessage(),
          entity.ownerId(),
          entity.resolutionNote(),
          entity.updatedAt());
      if (updated != 1) {
        session.rollback();
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      IntegrationTaskRowEntity saved = mapper.findIntegrationTaskById(entity.tenantId(), entity.id());
      session.commit();
      if (saved == null) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return InfraEntityConverter.toDomain(InfraRowMapper.toIntegrationTaskEntity(saved));
    }
  }

  @Override
  public Optional<IntegrationTask> findById(long tenantId, long taskId) {
    if (tenantId <= 0) {
      return Optional.empty();
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      IntegrationTaskRowEntity row = session.getMapper(InfraDomainMapper.class).findIntegrationTaskById(tenantId, taskId);
      return row == null
          ? Optional.empty()
          : Optional.of(InfraEntityConverter.toDomain(InfraRowMapper.toIntegrationTaskEntity(row)));
    }
  }

  @Override
  public List<IntegrationTask> listByTenant(long tenantId, IntegrationTaskStatus statusFilter) {
    if (tenantId <= 0) {
      return List.of();
    }
    String status = statusFilter == null ? null : statusFilter.name();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(InfraDomainMapper.class).listIntegrationTasks(tenantId, status).stream()
          .map(InfraRowMapper::toIntegrationTaskEntity)
          .map(InfraEntityConverter::toDomain)
          .toList();
    }
  }
}
