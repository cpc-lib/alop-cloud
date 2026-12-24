package com.company.alop.integration.infrastructure.persistence.converter;

import com.company.alop.integration.api.enums.CredentialStatus;
import com.company.alop.integration.api.enums.IntegrationTaskStatus;
import com.company.alop.integration.api.enums.ProviderStatus;
import com.company.alop.integration.api.enums.ProviderType;
import com.company.alop.integration.domain.credentialmetadata.CredentialMetadata;
import com.company.alop.integration.domain.integrationtask.IntegrationTask;
import com.company.alop.integration.domain.provider.ExternalProvider;
import com.company.alop.integration.domain.webhook.WebhookEndpoint;
import com.company.alop.integration.infrastructure.persistence.entity.CredentialMetadataEntity;
import com.company.alop.integration.infrastructure.persistence.entity.IntegrationProviderEntity;
import com.company.alop.integration.infrastructure.persistence.entity.IntegrationTaskEntity;
import com.company.alop.integration.infrastructure.persistence.entity.WebhookEndpointEntity;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** Bidirectional UTC-safe converters between persistence entities and domain aggregates. */
public final class IntegrationPersistenceConverter {

    private IntegrationPersistenceConverter() {
    }

    public static IntegrationProviderEntity toEntity(ExternalProvider provider) {
        return new IntegrationProviderEntity(
                provider.id(),
                provider.tenantId(),
                provider.providerCode(),
                provider.displayName(),
                provider.providerType().name(),
                provider.endpointUrl(),
                provider.credentialMetadataId(),
                provider.status().name(),
                provider.version(),
                toUtcDateTime(provider.updatedAt()));
    }

    public static ExternalProvider toDomain(IntegrationProviderEntity entity) {
        return new ExternalProvider(
                entity.id(),
                entity.tenantId(),
                entity.providerCode(),
                entity.displayName(),
                ProviderType.valueOf(entity.providerType()),
                entity.endpointUrl(),
                entity.credentialMetadataId(),
                ProviderStatus.valueOf(entity.status()),
                entity.version(),
                toUtcInstant(entity.updatedAt()));
    }

    public static CredentialMetadataEntity toEntity(CredentialMetadata metadata) {
        return new CredentialMetadataEntity(
                metadata.id(),
                metadata.tenantId(),
                metadata.providerCode(),
                metadata.keyAlias(),
                metadata.secretReference(),
                metadata.keyVersion(),
                metadata.status().name(),
                metadata.expiresAt() == null ? null : toUtcDateTime(metadata.expiresAt()),
                metadata.rotatedAt() == null ? null : toUtcDateTime(metadata.rotatedAt()),
                metadata.revokeReason(),
                metadata.version());
    }

    public static CredentialMetadata toDomain(CredentialMetadataEntity entity) {
        return new CredentialMetadata(
                entity.id(),
                entity.tenantId(),
                entity.providerCode(),
                entity.keyAlias(),
                entity.secretReference(),
                entity.keyVersion(),
                CredentialStatus.valueOf(entity.status()),
                entity.expiresAt() == null ? null : toUtcInstant(entity.expiresAt()),
                entity.rotatedAt() == null ? null : toUtcInstant(entity.rotatedAt()),
                entity.revokeReason(),
                entity.version());
    }

    public static WebhookEndpointEntity toEntity(WebhookEndpoint endpoint) {
        return new WebhookEndpointEntity(
                endpoint.id(),
                endpoint.tenantId(),
                endpoint.providerCode(),
                endpoint.callbackPath(),
                endpoint.signingSecretReference(),
                endpoint.enabled(),
                endpoint.version(),
                toUtcDateTime(endpoint.updatedAt()));
    }

    public static WebhookEndpoint toDomain(WebhookEndpointEntity entity) {
        return new WebhookEndpoint(
                entity.id(),
                entity.tenantId(),
                entity.providerCode(),
                entity.callbackPath(),
                entity.signingSecretReference(),
                entity.enabled(),
                entity.version(),
                toUtcInstant(entity.updatedAt()));
    }

    public static IntegrationTaskEntity toEntity(IntegrationTask task) {
        return new IntegrationTaskEntity(
                task.id(),
                task.tenantId(),
                task.taskType(),
                task.businessType(),
                task.businessId(),
                task.eventId(),
                task.status().name(),
                task.retryCount(),
                task.lastErrorCode(),
                task.lastErrorMessage(),
                task.ownerUserId(),
                task.manualRequired(),
                toUtcDateTime(task.updatedAt()));
    }

    public static IntegrationTask toDomain(IntegrationTaskEntity entity) {
        return new IntegrationTask(
                entity.id(),
                entity.tenantId(),
                entity.taskType(),
                entity.businessType(),
                entity.businessId(),
                entity.eventId(),
                IntegrationTaskStatus.valueOf(entity.status()),
                entity.retryCount(),
                entity.lastErrorCode(),
                entity.lastErrorMessage(),
                entity.ownerUserId(),
                entity.manualRequired(),
                toUtcInstant(entity.updatedAt()));
    }

    private static LocalDateTime toUtcDateTime(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant toUtcInstant(LocalDateTime dateTime) {
        return dateTime.toInstant(ZoneOffset.UTC);
    }
}
