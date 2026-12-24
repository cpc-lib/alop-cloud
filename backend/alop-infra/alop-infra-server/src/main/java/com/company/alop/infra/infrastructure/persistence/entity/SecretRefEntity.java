package com.company.alop.infra.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity for opaque {@code secret_ref} rows (never plaintext secrets). */
public record SecretRefEntity(
        long id,
        long tenantId,
        String secretKey,
        String provider,
        String vaultPath,
        int keyVersion,
        String maskedPreview,
        String status,
        int version,
        LocalDateTime updatedAt) {
}
