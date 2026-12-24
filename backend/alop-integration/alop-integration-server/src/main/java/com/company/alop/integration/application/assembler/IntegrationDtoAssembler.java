package com.company.alop.integration.application.assembler;

import com.company.alop.integration.api.dto.CredentialMetadataDto;
import com.company.alop.integration.api.dto.IntegrationHealthDto;
import com.company.alop.integration.api.dto.IntegrationProviderDto;
import com.company.alop.integration.api.dto.IntegrationTaskDto;
import com.company.alop.integration.api.dto.WebhookSubscriptionDto;
import com.company.alop.integration.domain.credentialmetadata.CredentialMetadata;
import com.company.alop.integration.domain.health.ProviderHealthSnapshot;
import com.company.alop.integration.domain.integrationtask.IntegrationTask;
import com.company.alop.integration.domain.provider.ExternalProvider;
import com.company.alop.integration.domain.webhook.WebhookEndpoint;

/** Maps integration domain aggregates and value objects to public API DTOs. */
public final class IntegrationDtoAssembler {

    private IntegrationDtoAssembler() {
    }

    public static IntegrationProviderDto toDto(ExternalProvider provider) {
        return new IntegrationProviderDto(
                provider.id(),
                provider.tenantId(),
                provider.providerCode(),
                provider.displayName(),
                provider.providerType(),
                provider.endpointUrl(),
                provider.credentialMetadataId(),
                provider.status(),
                provider.version(),
                provider.updatedAt());
    }

    public static CredentialMetadataDto toDto(CredentialMetadata metadata) {
        return new CredentialMetadataDto(
                metadata.id(),
                metadata.tenantId(),
                metadata.providerCode(),
                metadata.keyAlias(),
                metadata.secretReference(),
                metadata.keyVersion(),
                metadata.status(),
                metadata.expiresAt(),
                metadata.rotatedAt(),
                metadata.version());
    }

    public static WebhookSubscriptionDto toDto(WebhookEndpoint endpoint) {
        return new WebhookSubscriptionDto(
                endpoint.id(),
                endpoint.tenantId(),
                endpoint.providerCode(),
                endpoint.callbackPath(),
                endpoint.signingSecretReference(),
                endpoint.enabled(),
                endpoint.version(),
                endpoint.updatedAt());
    }

    public static IntegrationTaskDto toDto(IntegrationTask task) {
        return new IntegrationTaskDto(
                task.id(),
                task.tenantId(),
                task.taskType(),
                task.businessType(),
                task.businessId(),
                task.eventId(),
                task.status(),
                task.retryCount(),
                task.lastErrorCode(),
                task.lastErrorMessage(),
                task.manualRequired());
    }

    public static IntegrationHealthDto toDto(ProviderHealthSnapshot snapshot) {
        return new IntegrationHealthDto(
                snapshot.tenantId(),
                snapshot.providerCode(),
                snapshot.status(),
                snapshot.latencyMs(),
                snapshot.reason(),
                snapshot.checkedAt());
    }
}
