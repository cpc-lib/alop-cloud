package com.company.alop.integration.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity for credential metadata (references only, never plaintext secrets). */
public record CredentialMetadataEntity(
        long id,
        long tenantId,
        String providerCode,
        String keyAlias,
        String secretReference,
        int keyVersion,
        String status,
        LocalDateTime expiresAt,
        LocalDateTime rotatedAt,
        String revokeReason,
        int version) {
}
