package com.company.alop.integration.application.command;

import java.time.Instant;

/** Command to rotate credential metadata to a new secret reference and expiry timestamp. */
public record RotateCredentialMetadataCommand(
        long tenantId,
        long operatorId,
        long credentialMetadataId,
        String newSecretReference,
        Instant newExpiresAt,
        int expectedVersion,
        String traceId) {
}
