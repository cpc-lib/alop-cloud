package com.company.alop.integration.domain.provider;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.api.enums.ProviderStatus;
import com.company.alop.integration.api.enums.ProviderType;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import java.time.Instant;
import java.util.Objects;

/**
 * Aggregate root representing a tenant-scoped external provider registration.
 * Links to credentials strictly via {@code credentialMetadataId} (never plaintext secrets).
 */
public final class ExternalProvider {

    private final long id;
    private final long tenantId;
    private final String providerCode;
    private String displayName;
    private final ProviderType providerType;
    private String endpointUrl;
    private long credentialMetadataId;
    private ProviderStatus status;
    private int version;
    private Instant updatedAt;

    public ExternalProvider(
            long id,
            long tenantId,
            String providerCode,
            String displayName,
            ProviderType providerType,
            String endpointUrl,
            long credentialMetadataId,
            ProviderStatus status,
            int version,
            Instant updatedAt) {
        if (id <= 0 || tenantId <= 0 || credentialMetadataId <= 0) {
            throw new IllegalArgumentException("id, tenantId, and credentialMetadataId must be positive");
        }
        if (providerCode == null || providerCode.isBlank()) {
            throw new IllegalArgumentException("providerCode must not be blank");
        }
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        if (endpointUrl == null || endpointUrl.isBlank()) {
            throw new IllegalArgumentException("endpointUrl must not be blank");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.providerCode = providerCode.trim();
        this.displayName = displayName.trim();
        this.providerType = Objects.requireNonNull(providerType, "providerType");
        this.endpointUrl = endpointUrl.trim();
        this.credentialMetadataId = credentialMetadataId;
        this.status = Objects.requireNonNull(status, "status");
        this.version = Math.max(0, version);
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static ExternalProvider registerDraft(
            long id,
            long tenantId,
            String providerCode,
            String displayName,
            ProviderType providerType,
            String endpointUrl,
            long credentialMetadataId,
            Instant now) {
        return new ExternalProvider(
                id, tenantId, providerCode, displayName, providerType, endpointUrl,
                credentialMetadataId, ProviderStatus.DRAFT, 0, now);
    }

    public void activate(Instant now) {
        if (status != ProviderStatus.DRAFT && status != ProviderStatus.DEGRADED && status != ProviderStatus.SUSPENDED) {
            throw new BusinessException(IntegrationErrorCodes.INVALID_PROVIDER_STATE);
        }
        this.status = ProviderStatus.ACTIVE;
        bump(now);
    }

    public void markDegraded(Instant now) {
        if (status != ProviderStatus.ACTIVE) {
            throw new BusinessException(IntegrationErrorCodes.INVALID_PROVIDER_STATE);
        }
        this.status = ProviderStatus.DEGRADED;
        bump(now);
    }

    public void suspend(Instant now) {
        if (status != ProviderStatus.ACTIVE && status != ProviderStatus.DEGRADED) {
            throw new BusinessException(IntegrationErrorCodes.INVALID_PROVIDER_STATE);
        }
        this.status = ProviderStatus.SUSPENDED;
        bump(now);
    }

    public void retire(Instant now) {
        if (status == ProviderStatus.RETIRED) {
            throw new BusinessException(IntegrationErrorCodes.INVALID_PROVIDER_STATE);
        }
        this.status = ProviderStatus.RETIRED;
        bump(now);
    }

    public void updateEndpoint(String newEndpointUrl, String newDisplayName, Instant now) {
        if (status == ProviderStatus.RETIRED) {
            throw new BusinessException(IntegrationErrorCodes.INVALID_PROVIDER_STATE);
        }
        if (newEndpointUrl == null || newEndpointUrl.isBlank() || newDisplayName == null || newDisplayName.isBlank()) {
            throw new IllegalArgumentException("endpointUrl and displayName must not be blank");
        }
        this.endpointUrl = newEndpointUrl.trim();
        this.displayName = newDisplayName.trim();
        bump(now);
    }

    private void bump(Instant now) {
        this.version += 1;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public long id() { return id; }
    public long tenantId() { return tenantId; }
    public String providerCode() { return providerCode; }
    public String displayName() { return displayName; }
    public ProviderType providerType() { return providerType; }
    public String endpointUrl() { return endpointUrl; }
    public long credentialMetadataId() { return credentialMetadataId; }
    public ProviderStatus status() { return status; }
    public int version() { return version; }
    public Instant updatedAt() { return updatedAt; }
}
