package com.company.alop.infra.domain.secretref;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.infra.api.enums.SecretRefStatus;
import com.company.alop.infra.domain.model.InfraErrors;
import com.company.alop.infra.domain.policy.SecretRefValidationPolicy;
import java.time.Instant;
import java.util.Objects;

/**
 * Domain aggregate storing ONLY an opaque Vault/KMS secret reference.
 * Plaintext secrets are strictly rejected by {@link SecretRefValidationPolicy}.
 */
public final class SecretRef {

    private final long id;
    private final long tenantId;
    private final String secretKey;
    private final String provider;
    private String vaultPath;
    private int keyVersion;
    private final String maskedPreview;
    private SecretRefStatus status;
    private int version;
    private Instant updatedAt;

    public SecretRef(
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
        if (tenantId <= 0) {
            throw new BusinessException(InfraErrors.INFRA_TENANT_MISMATCH);
        }
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalArgumentException("secretKey must not be blank");
        }
        if (provider == null || provider.isBlank()) {
            throw new IllegalArgumentException("provider must not be blank");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.secretKey = secretKey.trim();
        this.provider = provider.trim();
        this.vaultPath = SecretRefValidationPolicy.validateAndNormalizeVaultPath(vaultPath);
        this.keyVersion = Math.max(1, keyVersion);
        this.maskedPreview = SecretRefValidationPolicy.sanitizeMaskedPreview(maskedPreview);
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.version = version;
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    public static SecretRef register(
            long id, long tenantId, String secretKey, String provider, String vaultPath, String maskedPreview, Instant now) {
        return new SecretRef(id, tenantId, secretKey, provider, vaultPath, 1, maskedPreview, SecretRefStatus.ACTIVE, 0, now);
    }

    public void rotate(String newVaultPath, int expectedVersion, Instant now) {
        if (this.status != SecretRefStatus.ACTIVE) {
            throw new BusinessException(InfraErrors.SECRET_REF_INVALID_STATE);
        }
        if (this.version != expectedVersion) {
            throw new BusinessException(InfraErrors.SECRET_REF_INVALID_STATE);
        }
        this.vaultPath = SecretRefValidationPolicy.validateAndNormalizeVaultPath(newVaultPath);
        this.keyVersion = this.keyVersion + 1;
        this.version = this.version + 1;
        this.updatedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void revoke(int expectedVersion, Instant now) {
        if (this.status == SecretRefStatus.REVOKED || this.version != expectedVersion) {
            throw new BusinessException(InfraErrors.SECRET_REF_INVALID_STATE);
        }
        this.status = SecretRefStatus.REVOKED;
        this.version = this.version + 1;
        this.updatedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void assertTenant(long expectedTenantId) {
        if (this.tenantId != expectedTenantId) {
            throw new BusinessException(InfraErrors.INFRA_TENANT_MISMATCH);
        }
    }

    public long id() { return id; }
    public long tenantId() { return tenantId; }
    public String secretKey() { return secretKey; }
    public String provider() { return provider; }
    public String vaultPath() { return vaultPath; }
    public int keyVersion() { return keyVersion; }
    public String maskedPreview() { return maskedPreview; }
    public SecretRefStatus status() { return status; }
    public int version() { return version; }
    public Instant updatedAt() { return updatedAt; }
}
