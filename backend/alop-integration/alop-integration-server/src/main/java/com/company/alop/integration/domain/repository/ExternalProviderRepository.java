package com.company.alop.integration.domain.repository;

import com.company.alop.integration.domain.provider.ExternalProvider;
import java.util.List;
import java.util.Optional;

/** Tenant-scoped repository port for {@link ExternalProvider}. */
public interface ExternalProviderRepository {

    Optional<ExternalProvider> findById(long tenantId, long id);

    Optional<ExternalProvider> findByCode(long tenantId, String providerCode);

    List<ExternalProvider> findAllByTenant(long tenantId);

    void save(ExternalProvider provider);

    /** Optimistic CAS update; throws conflict error if expectedVersion does not match. */
    void updateWithVersion(ExternalProvider provider, int expectedVersion);
}
