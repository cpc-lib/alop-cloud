package com.company.alop.integration.domain.credentialmetadata;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.api.enums.CredentialStatus;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import com.company.alop.integration.domain.policy.CredentialReferencePolicy;
import java.time.Instant;
import java.util.Objects;

/**
 * Credential metadata aggregate root.
 * Stores ONLY external secret references (e.g. {@code vault://...}, {@code kms://...}, {@code env://...}).
 * Plaintext secrets are strictly rejected by {@link CredentialReferencePolicy}.
 */
public final class CredentialMetadata {

    private final long id;
    private final long tenantId;
    private final String providerCode;
    private final String keyAlias;
    private String secretReference;
    private int keyVersion;
    private CredentialStatus status;
    private Instant expiresAt;
    private Instant rotatedAt;
    private String revokeReason;
    private int version;

    public CredentialMetadata(
            long id,
            long tenantId,
            String providerCode,
            String keyAlias,
            String secretReference,
            int keyVersion,
            CredentialStatus status,
            Instant expiresAt,
            Instant rotatedAt,
            String revokeReason,
            int version) {
        if (id <= 0 || tenantId <= 0) {
            throw new IllegalArgumentException("id and tenantId must be positive");
        }
        if (providerCode == null || providerCode.isBlank()) {
            throw new IllegalArgumentException("providerCode must not be blank");
        }
        if (keyAlias == null || keyAlias.isBlank()) {
            throw new IllegalArgumentException("keyAlias must not be blank");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.providerCode = providerCode.trim();
        this.keyAlias = keyAlias.trim();
        this.secretReference = CredentialReferencePolicy.validate(secretReference);
        this.keyVersion = Math.max(1, keyVersion);
        this.status = Objects.requireNonNull(status, "status");
        this.expiresAt = expiresAt;
        this.rotatedAt = rotatedAt;
        this.revokeReason = revokeReason;
        this.version = Math.max(0, version);
    }

    public static CredentialMetadata register(
            long id,
            long tenantId,
            String providerCode,
            String keyAlias,
            String secretReference,
            Instant expiresAt,
            Instant now) {
        return new CredentialMetadata(
                id, tenantId, providerCode, keyAlias, secretReference,
                1, CredentialStatus.ACTIVE, expiresAt, now, null, 0);
    }

    public boolean isExpired(Instant now) {
        return status == CredentialStatus.EXPIRED || (expiresAt != null && !expiresAt.isAfter(Objects.requireNonNull(now, "now")));
    }

    public boolean isUsable(Instant now) {
        return (status == CredentialStatus.ACTIVE || status == CredentialStatus.ROTATING) && !isExpired(now);
    }

    public void beginRotation(Instant now) {
        if (status != CredentialStatus.ACTIVE) {
            throw new BusinessException(IntegrationErrorCodes.CREDENTIAL_INVALID_STATE);
        }
        this.status = CredentialStatus.ROTATING;
        this.rotatedAt = Objects.requireNonNull(now, "now");
        this.version += 1;
    }

    public void completeRotation(String newSecretReference, Instant newExpiresAt, Instant now) {
        if (status != CredentialStatus.ACTIVE && status != CredentialStatus.ROTATING) {
            throw new BusinessException(IntegrationErrorCodes.CREDENTIAL_INVALID_STATE);
        }
        this.secretReference = CredentialReferencePolicy.validate(newSecretReference);
        this.keyVersion += 1;
        this.status = CredentialStatus.ACTIVE;
        this.expiresAt = newExpiresAt;
        this.rotatedAt = Objects.requireNonNull(now, "now");
        this.version += 1;
    }

    public void markExpired(Instant now) {
        if (status == CredentialStatus.REVOKED) {
            throw new BusinessException(IntegrationErrorCodes.CREDENTIAL_INVALID_STATE);
        }
        this.status = CredentialStatus.EXPIRED;
        this.rotatedAt = Objects.requireNonNull(now, "now");
        this.version += 1;
    }

    public void revoke(String reason, Instant now) {
        if (status == CredentialStatus.REVOKED) {
            throw new BusinessException(IntegrationErrorCodes.CREDENTIAL_INVALID_STATE);
        }
        this.status = CredentialStatus.REVOKED;
        this.revokeReason = reason;
        this.rotatedAt = Objects.requireNonNull(now, "now");
        this.version += 1;
    }

    public long id() { return id; }
    public long tenantId() { return tenantId; }
    public String providerCode() { return providerCode; }
    public String keyAlias() { return keyAlias; }
    public String secretReference() { return secretReference; }
    public int keyVersion() { return keyVersion; }
    public CredentialStatus status() { return status; }
    public Instant expiresAt() { return expiresAt; }
    public Instant rotatedAt() { return rotatedAt; }
    public String revokeReason() { return revokeReason; }
    public int version() { return version; }
}
