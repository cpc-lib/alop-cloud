package cc.ivera.alop.integration.infrastructure.persistence.repository;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.integration.api.enums.CredentialStatus;
import cc.ivera.alop.integration.domain.credentialmetadata.CredentialMetadata;
import cc.ivera.alop.integration.domain.model.IntegrationErrorCodes;
import cc.ivera.alop.integration.domain.policy.CredentialReferencePolicy;
import cc.ivera.alop.integration.domain.repository.CredentialMetadataRepository;
import cc.ivera.alop.integration.infrastructure.persistence.entity.CredentialMetadataRowEntity;
import cc.ivera.alop.integration.infrastructure.persistence.mapper.IntegrationDomainMapper;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-Plus XML backed, tenant-isolated, optimistic-CAS implementation of
 * {@link CredentialMetadataRepository}. Persists secret references ONLY.
 */
public class MyBatisCredentialMetadataRepository implements CredentialMetadataRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisCredentialMetadataRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public Optional<CredentialMetadata> findById(long tenantId, long id) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      CredentialMetadataRowEntity row = session.getMapper(IntegrationDomainMapper.class)
          .findCredentialById(tenantId, id);
      return row == null ? Optional.empty() : Optional.of(toDomain(row));
    }
  }

  @Override
  public List<CredentialMetadata> findByProviderCode(long tenantId, String providerCode) {
    if (providerCode == null || providerCode.isBlank()) {
      return List.of();
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(IntegrationDomainMapper.class)
          .findCredentialsByProviderCode(tenantId, providerCode.trim()).stream()
          .map(MyBatisCredentialMetadataRepository::toDomain)
          .toList();
    }
  }

  @Override
  public void save(CredentialMetadata metadata) {
    Objects.requireNonNull(metadata, "metadata must not be null");
    String validatedRef = CredentialReferencePolicy.validate(metadata.secretReference());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      session.getMapper(IntegrationDomainMapper.class).insertCredential(
          metadata.id(),
          metadata.tenantId(),
          metadata.providerCode(),
          metadata.keyAlias(),
          validatedRef,
          metadata.keyVersion(),
          metadata.status().name(),
          IntegrationRowMapper.toUtcDateTime(metadata.expiresAt()),
          IntegrationRowMapper.toUtcDateTime(metadata.rotatedAt()),
          metadata.revokeReason(),
          metadata.version());
      session.commit();
    }
  }

  @Override
  public void updateWithVersion(CredentialMetadata metadata, int expectedVersion) {
    Objects.requireNonNull(metadata, "metadata must not be null");
    String validatedRef = CredentialReferencePolicy.validate(metadata.secretReference());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      IntegrationDomainMapper mapper = session.getMapper(IntegrationDomainMapper.class);
      int updated = mapper.updateCredentialCas(
          metadata.id(),
          metadata.tenantId(),
          expectedVersion,
          validatedRef,
          metadata.keyVersion(),
          metadata.status().name(),
          IntegrationRowMapper.toUtcDateTime(metadata.expiresAt()),
          IntegrationRowMapper.toUtcDateTime(metadata.rotatedAt()),
          metadata.revokeReason());
      if (updated == 1) {
        session.commit();
        return;
      }
      Integer exists = mapper.existsCredential(metadata.tenantId(), metadata.id());
      session.rollback();
      if (exists == null) {
        throw new BusinessException(IntegrationErrorCodes.CREDENTIAL_NOT_FOUND);
      }
      throw new BusinessException(IntegrationErrorCodes.OPTIMISTIC_VERSION_CONFLICT);
    }
  }

  private static CredentialMetadata toDomain(CredentialMetadataRowEntity row) {
    return new CredentialMetadata(
        row.getId(),
        row.getTenantId(),
        row.getProviderCode(),
        row.getKeyAlias(),
        row.getSecretReference(),
        row.getKeyVersion(),
        CredentialStatus.valueOf(row.getStatus()),
        IntegrationRowMapper.toInstant(row.getExpiresAt()),
        IntegrationRowMapper.toInstant(row.getRotatedAt()),
        row.getRevokeReason(),
        row.getVersion());
  }
}
