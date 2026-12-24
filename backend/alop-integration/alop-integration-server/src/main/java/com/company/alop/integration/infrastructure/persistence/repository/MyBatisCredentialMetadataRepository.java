package com.company.alop.integration.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.api.enums.CredentialStatus;
import com.company.alop.integration.domain.credentialmetadata.CredentialMetadata;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import com.company.alop.integration.domain.policy.CredentialReferencePolicy;
import com.company.alop.integration.domain.repository.CredentialMetadataRepository;
import com.company.alop.integration.infrastructure.persistence.mapper.IntegrationDomainMapper;
import java.util.List;
import java.util.Map;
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
      Map<String, Object> row = session.getMapper(IntegrationDomainMapper.class)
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

  private static CredentialMetadata toDomain(Map<String, Object> row) {
    return new CredentialMetadata(
        IntegrationRowMapper.asLong(row, "id"),
        IntegrationRowMapper.asLong(row, "tenant_id"),
        IntegrationRowMapper.asString(row, "provider_code"),
        IntegrationRowMapper.asString(row, "key_alias"),
        IntegrationRowMapper.asString(row, "secret_reference"),
        IntegrationRowMapper.asInt(row, "key_version"),
        CredentialStatus.valueOf(IntegrationRowMapper.asString(row, "status")),
        IntegrationRowMapper.asInstant(row, "expires_at"),
        IntegrationRowMapper.asInstant(row, "rotated_at"),
        IntegrationRowMapper.asString(row, "revoke_reason"),
        IntegrationRowMapper.asInt(row, "version"));
  }
}
