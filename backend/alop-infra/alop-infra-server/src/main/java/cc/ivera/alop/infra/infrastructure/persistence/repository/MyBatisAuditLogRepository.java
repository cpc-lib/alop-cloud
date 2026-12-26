package cc.ivera.alop.infra.infrastructure.persistence.repository;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.infra.api.enums.AuditCategory;
import cc.ivera.alop.infra.domain.audit.AuditEntry;
import cc.ivera.alop.infra.domain.model.InfraErrors;
import cc.ivera.alop.infra.domain.repository.AuditLogRepository;
import cc.ivera.alop.infra.infrastructure.persistence.converter.InfraEntityConverter;
import cc.ivera.alop.infra.infrastructure.persistence.entity.AuditLogEntity;
import cc.ivera.alop.infra.infrastructure.persistence.entity.AuditLogRowEntity;
import cc.ivera.alop.infra.infrastructure.persistence.mapper.InfraDomainMapper;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Append-only, tenant-scoped MyBatis-Plus XML {@link AuditLogRepository}.
 * Intentionally provides no update or delete operations.
 */
public class MyBatisAuditLogRepository implements AuditLogRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisAuditLogRepository(DataSource dataSource) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(InfraDomainMapper.class),
        List.of("mapper/InfraDomainMapper.xml")));
  }

  public MyBatisAuditLogRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public AuditEntry append(AuditEntry entry) {
    Objects.requireNonNull(entry, "entry must not be null");
    AuditLogEntity entity = InfraEntityConverter.toEntity(entry);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      InfraDomainMapper mapper = session.getMapper(InfraDomainMapper.class);
      try {
        mapper.insertAuditLog(
            entity.id(),
            entity.tenantId(),
            entity.actorId(),
            entity.category(),
            entity.action(),
            entity.resourceType(),
            entity.resourceId(),
            entity.beforeDigest(),
            entity.afterDigest(),
            entity.traceId(),
            entity.immutable() ? 1 : 0,
            entity.occurredAt());
        session.commit();
        return InfraEntityConverter.toDomain(entity);
      } catch (PersistenceException ex) {
        session.rollback();
        if (!InfraRowMapper.isDuplicateKey(ex)) {
          throw ex;
        }
        AuditLogRowEntity existing = mapper.findAuditLogById(entity.tenantId(), entity.id());
        if (existing == null) {
          throw new BusinessException(InfraErrors.INFRA_TENANT_MISMATCH);
        }
        return InfraEntityConverter.toDomain(InfraRowMapper.toAuditLogEntity(existing));
      }
    }
  }

  @Override
  public Optional<AuditEntry> findById(long tenantId, long auditId) {
    if (tenantId <= 0) {
      return Optional.empty();
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AuditLogRowEntity row = session.getMapper(InfraDomainMapper.class).findAuditLogById(tenantId, auditId);
      return row == null ? Optional.empty() : Optional.of(InfraEntityConverter.toDomain(InfraRowMapper.toAuditLogEntity(row)));
    }
  }

  @Override
  public List<AuditEntry> listByTenant(long tenantId, AuditCategory categoryFilter) {
    if (tenantId <= 0) {
      return List.of();
    }
    String category = categoryFilter == null ? null : categoryFilter.name();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(InfraDomainMapper.class).listAuditLogs(tenantId, category).stream()
          .map(InfraRowMapper::toAuditLogEntity)
          .map(InfraEntityConverter::toDomain)
          .toList();
    }
  }
}
