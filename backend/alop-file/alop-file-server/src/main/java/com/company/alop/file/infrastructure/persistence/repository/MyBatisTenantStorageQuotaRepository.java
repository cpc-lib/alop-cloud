package com.company.alop.file.infrastructure.persistence.repository;

import com.company.alop.file.domain.quota.TenantStorageQuota;
import com.company.alop.file.domain.repository.TenantStorageQuotaRepository;
import com.company.alop.file.infrastructure.persistence.converter.FilePersistenceConverter;
import com.company.alop.file.infrastructure.persistence.entity.TenantStorageQuotaEntity;
import com.company.alop.file.infrastructure.persistence.mapper.FileStorageMapper;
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
