package com.company.alop.integration.api.dto;

import com.company.alop.integration.api.enums.CredentialStatus;
import java.time.Instant;

/** Public DTO describing credential metadata. Only {@code secretReference} is exposed — never secret bytes. */
public record CredentialMetadataDto(
        long id,
        long tenantId,
        String providerCode,
        String keyAlias,
        String secretReference,
        int keyVersion,
        CredentialStatus status,
        Instant expiresAt,
        Instant rotatedAt,
        int version) {
}
