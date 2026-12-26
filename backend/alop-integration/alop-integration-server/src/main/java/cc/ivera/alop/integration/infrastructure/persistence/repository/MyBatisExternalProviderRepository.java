package cc.ivera.alop.integration.infrastructure.persistence.repository;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.integration.api.enums.ProviderStatus;
import cc.ivera.alop.integration.api.enums.ProviderType;
import cc.ivera.alop.integration.domain.model.IntegrationErrorCodes;
import cc.ivera.alop.integration.domain.provider.ExternalProvider;
import cc.ivera.alop.integration.domain.repository.ExternalProviderRepository;
import cc.ivera.alop.integration.infrastructure.persistence.entity.ExternalProviderRowEntity;
import cc.ivera.alop.integration.infrastructure.persistence.mapper.IntegrationDomainMapper;
import java.util.List;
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
      ExternalProviderRowEntity row = session.getMapper(IntegrationDomainMapper.class)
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
      ExternalProviderRowEntity row = session.getMapper(IntegrationDomainMapper.class)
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

  private static ExternalProvider toDomain(ExternalProviderRowEntity row) {
    return new ExternalProvider(
        row.getId(),
        row.getTenantId(),
        row.getProviderCode(),
        row.getDisplayName(),
        ProviderType.valueOf(row.getProviderType()),
        row.getEndpointUrl(),
        row.getCredentialMetadataId(),
        ProviderStatus.valueOf(row.getStatus()),
        row.getVersion(),
        IntegrationRowMapper.toInstant(row.getUpdatedAt()));
  }
}
