package com.company.alop.integration.domain.repository;

import com.company.alop.integration.domain.credentialmetadata.CredentialMetadata;
import java.util.List;
import java.util.Optional;

/** Tenant-scoped repository port for {@link CredentialMetadata}. */
public interface CredentialMetadataRepository {

    Optional<CredentialMetadata> findById(long tenantId, long id);

    List<CredentialMetadata> findByProviderCode(long tenantId, String providerCode);

    void save(CredentialMetadata metadata);

    /** Optimistic CAS update; throws conflict error if expectedVersion does not match. */
    void updateWithVersion(CredentialMetadata metadata, int expectedVersion);
}
