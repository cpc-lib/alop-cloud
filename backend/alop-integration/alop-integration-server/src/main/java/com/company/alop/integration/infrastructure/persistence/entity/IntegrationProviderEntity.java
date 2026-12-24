package com.company.alop.integration.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity for registered external providers. */
public record IntegrationProviderEntity(
        long id,
        long tenantId,
        String providerCode,
        String displayName,
        String providerType,
        String endpointUrl,
        long credentialMetadataId,
        String status,
        int version,
        LocalDateTime updatedAt) {
}
