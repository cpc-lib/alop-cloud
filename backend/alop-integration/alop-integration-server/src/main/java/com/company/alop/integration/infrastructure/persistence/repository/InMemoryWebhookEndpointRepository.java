package com.company.alop.integration.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import com.company.alop.integration.domain.repository.WebhookEndpointRepository;
import com.company.alop.integration.domain.webhook.WebhookEndpoint;
import com.company.alop.integration.infrastructure.persistence.converter.IntegrationPersistenceConverter;
import com.company.alop.integration.infrastructure.persistence.entity.WebhookEndpointEntity;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe, tenant-isolated, optimistic-version CAS implementation of {@link WebhookEndpointRepository}.
 */
public class InMemoryWebhookEndpointRepository implements WebhookEndpointRepository {

    private final ConcurrentHashMap<Long, WebhookEndpointEntity> store = new ConcurrentHashMap<>();

    @Override
    public Optional<WebhookEndpoint> findById(long tenantId, long id) {
        WebhookEndpointEntity entity = store.get(id);
        if (entity == null || entity.tenantId() != tenantId) {
            return Optional.empty();
        }
        return Optional.of(IntegrationPersistenceConverter.toDomain(entity));
    }

    @Override
    public Optional<WebhookEndpoint> findByPath(long tenantId, String callbackPath) {
        if (callbackPath == null || callbackPath.isBlank()) {
            return Optional.empty();
        }
        return store.values().stream()
                .filter(e -> e.tenantId() == tenantId && e.callbackPath().equals(callbackPath))
                .findFirst()
                .map(IntegrationPersistenceConverter::toDomain);
    }

    @Override
    public List<WebhookEndpoint> findByProviderCode(long tenantId, String providerCode) {
        if (providerCode == null || providerCode.isBlank()) {
            return List.of();
        }
        return store.values().stream()
                .filter(e -> e.tenantId() == tenantId && e.providerCode().equals(providerCode))
                .map(IntegrationPersistenceConverter::toDomain)
                .toList();
    }

    @Override
    public void save(WebhookEndpoint endpoint) {
        store.put(endpoint.id(), IntegrationPersistenceConverter.toEntity(endpoint));
    }

    @Override
    public void updateWithVersion(WebhookEndpoint endpoint, int expectedVersion) {
        WebhookEndpointEntity updated = IntegrationPersistenceConverter.toEntity(endpoint);
        store.compute(endpoint.id(), (id, current) -> {
            if (current == null || current.tenantId() != endpoint.tenantId()) {
                throw new BusinessException(IntegrationErrorCodes.WEBHOOK_NOT_FOUND);
            }
            if (current.version() != expectedVersion) {
                throw new BusinessException(IntegrationErrorCodes.OPTIMISTIC_VERSION_CONFLICT);
            }
            return updated;
        });
    }
}
