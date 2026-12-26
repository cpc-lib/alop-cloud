package cc.ivera.alop.file.infrastructure.persistence.repository;

import cc.ivera.alop.file.domain.quota.TenantStorageQuota;
import cc.ivera.alop.file.domain.repository.TenantStorageQuotaRepository;
import cc.ivera.alop.file.infrastructure.persistence.converter.FilePersistenceConverter;
import cc.ivera.alop.file.infrastructure.persistence.entity.TenantStorageQuotaEntity;
import cc.ivera.alop.file.infrastructure.persistence.mapper.FileStorageMapper;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus XML backed repository implementation for {@link TenantStorageQuota}. */
public class MyBatisTenantStorageQuotaRepository implements TenantStorageQuotaRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisTenantStorageQuotaRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public Optional<TenantStorageQuota> findByTenantId(long tenantId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      TenantStorageQuotaEntity entity = FilePersistenceConverter.toQuotaEntity(
          tenantId, session.getMapper(FileStorageMapper.class).findQuota(tenantId));
      return Optional.ofNullable(FilePersistenceConverter.toDomain(entity));
    }
  }

  @Override
  public boolean consumeCas(long tenantId, long sizeBytes, int expectedVersion) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(FileStorageMapper.class)
          .consumeQuotaCas(tenantId, sizeBytes, expectedVersion) == 1;
    }
  }
}
