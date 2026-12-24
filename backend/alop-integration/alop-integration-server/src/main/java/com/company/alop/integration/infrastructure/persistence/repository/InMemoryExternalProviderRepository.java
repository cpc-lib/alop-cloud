package com.company.alop.integration.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import com.company.alop.integration.domain.provider.ExternalProvider;
import com.company.alop.integration.domain.repository.ExternalProviderRepository;
import com.company.alop.integration.infrastructure.persistence.converter.IntegrationPersistenceConverter;
import com.company.alop.integration.infrastructure.persistence.entity.IntegrationProviderEntity;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe, tenant-isolated, optimistic-version CAS implementation of {@link ExternalProviderRepository}.
 */
public class InMemoryExternalProviderRepository implements ExternalProviderRepository {

    private final ConcurrentHashMap<Long, IntegrationProviderEntity> store = new ConcurrentHashMap<>();

    @Override
    public Optional<ExternalProvider> findById(long tenantId, long id) {
        IntegrationProviderEntity entity = store.get(id);
        if (entity == null || entity.tenantId() != tenantId) {
            return Optional.empty();
        }
        return Optional.of(IntegrationPersistenceConverter.toDomain(entity));
    }

    @Override
    public Optional<ExternalProvider> findByCode(long tenantId, String providerCode) {
        if (providerCode == null || providerCode.isBlank()) {
            return Optional.empty();
        }
        return store.values().stream()
                .filter(e -> e.tenantId() == tenantId && e.providerCode().equals(providerCode))
                .findFirst()
                .map(IntegrationPersistenceConverter::toDomain);
    }

    @Override
    public List<ExternalProvider> findAllByTenant(long tenantId) {
        return store.values().stream()
                .filter(e -> e.tenantId() == tenantId)
                .map(IntegrationPersistenceConverter::toDomain)
                .toList();
    }

    @Override
    public void save(ExternalProvider provider) {
        store.put(provider.id(), IntegrationPersistenceConverter.toEntity(provider));
    }

    @Override
    public void updateWithVersion(ExternalProvider provider, int expectedVersion) {
        IntegrationProviderEntity updated = IntegrationPersistenceConverter.toEntity(provider);
        store.compute(provider.id(), (id, current) -> {
            if (current == null || current.tenantId() != provider.tenantId()) {
                throw new BusinessException(IntegrationErrorCodes.PROVIDER_NOT_FOUND);
            }
            if (current.version() != expectedVersion) {
                throw new BusinessException(IntegrationErrorCodes.OPTIMISTIC_VERSION_CONFLICT);
            }
            return updated;
        });
    }
}
