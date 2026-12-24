package com.company.alop.integration.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.domain.credentialmetadata.CredentialMetadata;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import com.company.alop.integration.domain.repository.CredentialMetadataRepository;
import com.company.alop.integration.infrastructure.persistence.converter.IntegrationPersistenceConverter;
import com.company.alop.integration.infrastructure.persistence.entity.CredentialMetadataEntity;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe, tenant-isolated, optimistic-version CAS implementation of {@link CredentialMetadataRepository}.
 */
public class InMemoryCredentialMetadataRepository implements CredentialMetadataRepository {

    private final ConcurrentHashMap<Long, CredentialMetadataEntity> store = new ConcurrentHashMap<>();

    @Override
    public Optional<CredentialMetadata> findById(long tenantId, long id) {
        CredentialMetadataEntity entity = store.get(id);
        if (entity == null || entity.tenantId() != tenantId) {
            return Optional.empty();
        }
        return Optional.of(IntegrationPersistenceConverter.toDomain(entity));
    }

    @Override
    public List<CredentialMetadata> findByProviderCode(long tenantId, String providerCode) {
        if (providerCode == null || providerCode.isBlank()) {
            return List.of();
        }
        return store.values().stream()
                .filter(e -> e.tenantId() == tenantId && e.providerCode().equals(providerCode))
                .map(IntegrationPersistenceConverter::toDomain)
                .toList();
    }

    @Override
    public void save(CredentialMetadata metadata) {
        store.put(metadata.id(), IntegrationPersistenceConverter.toEntity(metadata));
    }

    @Override
    public void updateWithVersion(CredentialMetadata metadata, int expectedVersion) {
        CredentialMetadataEntity updated = IntegrationPersistenceConverter.toEntity(metadata);
        store.compute(metadata.id(), (id, current) -> {
            if (current == null || current.tenantId() != metadata.tenantId()) {
                throw new BusinessException(IntegrationErrorCodes.CREDENTIAL_NOT_FOUND);
            }
            if (current.version() != expectedVersion) {
                throw new BusinessException(IntegrationErrorCodes.OPTIMISTIC_VERSION_CONFLICT);
            }
            return updated;
        });
    }
}
