package com.company.alop.integration.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.api.enums.ProviderStatus;
import com.company.alop.integration.api.enums.ProviderType;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import com.company.alop.integration.domain.provider.ExternalProvider;
import com.company.alop.integration.domain.repository.ExternalProviderRepository;
import com.company.alop.integration.infrastructure.persistence.mapper.IntegrationDomainMapper;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-Plus XML backed, tenant-isolated, optimistic-CAS implementation of
 * {@link ExternalProviderRepository}.
 */
public class MyBatisExternalProviderRepository implements ExternalProviderRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisExternalProviderRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public Optional<ExternalProvider> findById(long tenantId, long id) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(IntegrationDomainMapper.class)
          .findProviderById(tenantId, id);
      return row == null ? Optional.empty() : Optional.of(toDomain(row));
    }
  }

  @Override
  public Optional<ExternalProvider> findByCode(long tenantId, String providerCode) {
    if (providerCode == null || providerCode.isBlank()) {
      return Optional.empty();
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(IntegrationDomainMapper.class)
          .findProviderByCode(tenantId, providerCode.trim());
      return row == null ? Optional.empty() : Optional.of(toDomain(row));
    }
  }

  @Override
  public List<ExternalProvider> findAllByTenant(long tenantId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(IntegrationDomainMapper.class)
          .findProvidersByTenant(tenantId).stream()
          .map(MyBatisExternalProviderRepository::toDomain)
          .toList();
    }
  }

  @Override
  public void save(ExternalProvider provider) {
    Objects.requireNonNull(provider, "provider must not be null");
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      session.getMapper(IntegrationDomainMapper.class).insertProvider(
          provider.id(),
          provider.tenantId(),
          provider.providerCode(),
          provider.displayName(),
          provider.providerType().name(),
          provider.endpointUrl(),
          provider.credentialMetadataId(),
          provider.status().name(),
          provider.version(),
          IntegrationRowMapper.toUtcDateTime(provider.updatedAt()));
      session.commit();
    }
  }

  @Override
  public void updateWithVersion(ExternalProvider provider, int expectedVersion) {
    Objects.requireNonNull(provider, "provider must not be null");
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      IntegrationDomainMapper mapper = session.getMapper(IntegrationDomainMapper.class);
      int updated = mapper.updateProviderCas(
          provider.id(),
          provider.tenantId(),
          expectedVersion,
          provider.displayName(),
          provider.endpointUrl(),
          provider.credentialMetadataId(),
          provider.status().name(),
          IntegrationRowMapper.toUtcDateTime(provider.updatedAt()));
      if (updated == 1) {
        session.commit();
        return;
      }
      Integer exists = mapper.existsProvider(provider.tenantId(), provider.id());
      session.rollback();
      if (exists == null) {
        throw new BusinessException(IntegrationErrorCodes.PROVIDER_NOT_FOUND);
      }
      throw new BusinessException(IntegrationErrorCodes.OPTIMISTIC_VERSION_CONFLICT);
    }
  }

  private static ExternalProvider toDomain(Map<String, Object> row) {
    return new ExternalProvider(
        IntegrationRowMapper.asLong(row, "id"),
        IntegrationRowMapper.asLong(row, "tenant_id"),
        IntegrationRowMapper.asString(row, "provider_code"),
        IntegrationRowMapper.asString(row, "display_name"),
        ProviderType.valueOf(IntegrationRowMapper.asString(row, "provider_type")),
        IntegrationRowMapper.asString(row, "endpoint_url"),
        IntegrationRowMapper.asLong(row, "credential_metadata_id"),
        ProviderStatus.valueOf(IntegrationRowMapper.asString(row, "status")),
        IntegrationRowMapper.asInt(row, "version"),
        IntegrationRowMapper.asInstant(row, "updated_at"));
  }
}
