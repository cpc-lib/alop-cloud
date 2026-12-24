package com.company.alop.integration.application.command;

import java.time.Instant;

/** Command to register external credential metadata (reference only, never plaintext secrets). */
public record RegisterCredentialMetadataCommand(
        long tenantId,
        long operatorId,
        String providerCode,
        String keyAlias,
        String secretReference,
        Instant expiresAt,
        String traceId) {
}
