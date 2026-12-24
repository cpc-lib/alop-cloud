package com.company.alop.integration.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import com.company.alop.integration.domain.policy.CredentialReferencePolicy;
import com.company.alop.integration.domain.repository.WebhookEndpointRepository;
import com.company.alop.integration.domain.webhook.WebhookEndpoint;
import com.company.alop.integration.infrastructure.persistence.mapper.IntegrationDomainMapper;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-Plus XML backed, tenant-isolated, optimistic-CAS implementation of
 * {@link WebhookEndpointRepository}. Persists signing secret references ONLY.
 */
public class MyBatisWebhookEndpointRepository implements WebhookEndpointRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisWebhookEndpointRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public Optional<WebhookEndpoint> findById(long tenantId, long id) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(IntegrationDomainMapper.class)
          .findWebhookById(tenantId, id);
      return row == null ? Optional.empty() : Optional.of(toDomain(row));
    }
  }

  @Override
  public Optional<WebhookEndpoint> findByPath(long tenantId, String callbackPath) {
    if (callbackPath == null || callbackPath.isBlank()) {
      return Optional.empty();
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(IntegrationDomainMapper.class)
          .findWebhookByPath(tenantId, callbackPath.trim());
      return row == null ? Optional.empty() : Optional.of(toDomain(row));
    }
  }

  @Override
  public List<WebhookEndpoint> findByProviderCode(long tenantId, String providerCode) {
    if (providerCode == null || providerCode.isBlank()) {
      return List.of();
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(IntegrationDomainMapper.class)
          .findWebhooksByProviderCode(tenantId, providerCode.trim()).stream()
          .map(MyBatisWebhookEndpointRepository::toDomain)
          .toList();
    }
  }

  @Override
  public void save(WebhookEndpoint endpoint) {
    Objects.requireNonNull(endpoint, "endpoint must not be null");
    String validatedRef = CredentialReferencePolicy.validate(endpoint.signingSecretReference());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      session.getMapper(IntegrationDomainMapper.class).insertWebhook(
          endpoint.id(),
          endpoint.tenantId(),
          endpoint.providerCode(),
          endpoint.callbackPath(),
          validatedRef,
          endpoint.enabled() ? 1 : 0,
          endpoint.version(),
          IntegrationRowMapper.toUtcDateTime(endpoint.updatedAt()));
      session.commit();
    }
  }

  @Override
  public void updateWithVersion(WebhookEndpoint endpoint, int expectedVersion) {
    Objects.requireNonNull(endpoint, "endpoint must not be null");
    String validatedRef = CredentialReferencePolicy.validate(endpoint.signingSecretReference());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      IntegrationDomainMapper mapper = session.getMapper(IntegrationDomainMapper.class);
      int updated = mapper.updateWebhookCas(
          endpoint.id(),
          endpoint.tenantId(),
          expectedVersion,
          validatedRef,
          endpoint.enabled() ? 1 : 0,
          IntegrationRowMapper.toUtcDateTime(endpoint.updatedAt()));
      if (updated == 1) {
        session.commit();
        return;
      }
      Integer exists = mapper.existsWebhook(endpoint.tenantId(), endpoint.id());
      session.rollback();
      if (exists == null) {
        throw new BusinessException(IntegrationErrorCodes.WEBHOOK_NOT_FOUND);
      }
      throw new BusinessException(IntegrationErrorCodes.OPTIMISTIC_VERSION_CONFLICT);
    }
  }

  private static WebhookEndpoint toDomain(Map<String, Object> row) {
    return new WebhookEndpoint(
        IntegrationRowMapper.asLong(row, "id"),
        IntegrationRowMapper.asLong(row, "tenant_id"),
        IntegrationRowMapper.asString(row, "provider_code"),
        IntegrationRowMapper.asString(row, "callback_path"),
        IntegrationRowMapper.asString(row, "signing_secret_reference"),
        IntegrationRowMapper.asBoolean(row, "enabled"),
        IntegrationRowMapper.asInt(row, "version"),
        IntegrationRowMapper.asInstant(row, "updated_at"));
  }
}
