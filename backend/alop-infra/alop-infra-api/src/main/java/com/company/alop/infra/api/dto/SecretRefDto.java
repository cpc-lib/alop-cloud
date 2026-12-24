package com.company.alop.infra.api.dto;

import com.company.alop.infra.api.enums.SecretRefStatus;
import java.time.Instant;

/** Read model for an opaque KMS/Vault secret reference. Never contains plaintext secret values. */
public record SecretRefDto(
        long id,
        long tenantId,
        String secretKey,
        String provider,
        String vaultPath,
        int keyVersion,
        String maskedPreview,
        SecretRefStatus status,
        int version,
        Instant updatedAt) {
}
