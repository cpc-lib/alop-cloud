package com.company.alop.framework.idempotency;

import java.time.Instant;
import java.util.Objects;

/**
 * Persisted or in-memory state record for an idempotent command execution.
 */
public record IdempotencyRecord(
        IdempotencyKey idempotencyKey,
        String payloadHash,
        Status status,
        String resultReference,
        Instant createdAt,
        Instant expiresAt
) {

    public enum Status {
        PROCESSING,
        COMPLETED,
        FAILED
    }

    public IdempotencyRecord {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        if (payloadHash == null || payloadHash.isBlank()) {
            throw new IllegalArgumentException("payloadHash must not be blank");
        }
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("expiresAt must be after createdAt");
        }
        payloadHash = payloadHash.trim();
        resultReference = resultReference == null ? "" : resultReference.trim();
    }

    public boolean isExpired(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        return !now.isBefore(expiresAt);
    }

    public boolean matchesPayload(String candidateHash) {
        return candidateHash != null && payloadHash.equals(candidateHash.trim());
    }

    public IdempotencyRecord withStatus(Status newStatus, String newResultReference) {
        return new IdempotencyRecord(idempotencyKey, payloadHash, newStatus, newResultReference, createdAt, expiresAt);
    }
}
